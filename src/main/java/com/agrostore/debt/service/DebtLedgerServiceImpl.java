package com.agrostore.debt.service;

import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.debt.domain.DebtBalanceAssembler;
import com.agrostore.debt.domain.DebtBalanceAssembler.DebtProjection;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.event.DebtBalanceChangedEvent;
import com.agrostore.debt.exception.DebtLedgerInvariantException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.DebtLedgerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * The single writer of the append-only ledger and of the {@code customers} balance caches
 * (D2, D4, D5). It never decides anything: the caller has already mutated
 * {@code customer_debts} under the customer lock and passes the matching signed deltas.
 * This class derives {@code amount} and {@code balance_after}, writes the entry, moves the
 * caches and then re-checks every invariant of TRD §5.8 against {@code customer_debts}.
 * A broken invariant is a bug, so it raises {@link DebtLedgerInvariantException} (500) and
 * the whole transaction rolls back — the ledger is never half-written.
 */
@Service
public class DebtLedgerServiceImpl implements IDebtLedgerService {

    private static final Logger log = LoggerFactory.getLogger(DebtLedgerServiceImpl.class);

    private final CustomerDebtRepository debtRepository;
    private final CustomerRepository customerRepository;
    private final DebtLedgerRepository ledgerRepository;
    private final DebtBalanceAssembler assembler;
    private final CurrentActor currentActor;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public DebtLedgerServiceImpl(CustomerDebtRepository debtRepository,
                                 CustomerRepository customerRepository,
                                 DebtLedgerRepository ledgerRepository,
                                 DebtBalanceAssembler assembler,
                                 CurrentActor currentActor,
                                 ApplicationEventPublisher events,
                                 Clock clock) {
        this.debtRepository = debtRepository;
        this.customerRepository = customerRepository;
        this.ledgerRepository = ledgerRepository;
        this.assembler = assembler;
        this.currentActor = currentActor;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Customer lockCustomerForDebtWrite(Long customerId) {
        return debtRepository.lockCustomer(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerDebt> openDebtsFifo(Long customerId) {
        return debtRepository.findOpenFifo(customerId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public DebtLedgerEntry append(LedgerEntryCommand command) {
        Customer customer = command.customer();
        BigDecimal newPrincipal = Money.of(customer.getDebtPrincipal().add(command.principalDelta()));
        BigDecimal newInterest = Money.of(customer.getDebtInterest().add(command.interestDelta()));
        BigDecimal newPrepaid = Money.of(customer.getDebtPrepaid().add(command.prepaidDelta()));
        requireNonNegative(customer, command, newPrincipal, newInterest, newPrepaid);

        customer.recomputeCaches(newPrincipal, newInterest, newPrepaid);

        // Invariant 3: balance_after of the newest entry is the live balance. Kept signed,
        // so a customer holding store credit reads as negative here; only the DEBT-04
        // summary clamps it at zero (D6, §F).
        BigDecimal balanceAfter = Money.of(newPrincipal.add(newInterest).subtract(newPrepaid));
        LocalDateTime occurredAt = command.occurredAt() == null
                ? LocalDateTime.now(clock)
                : command.occurredAt();

        DebtLedgerEntry entry = ledgerRepository.save(new DebtLedgerEntry(
                customer, command.debt(), command.entryType(), command.amount(), balanceAfter,
                command.principalDelta(), command.interestDelta(), command.prepaidDelta(),
                command.refType(), command.refId(), command.rateApplied(), command.daysAccrued(),
                occurredAt, command.note(), currentActor.name()));

        // A locking read: it flushes the caller's debt mutations first and, unlike a plain
        // SELECT under REPEATABLE READ, it cannot return a pre-lock snapshot. That is what
        // turns a lost update into a rolled-back DEBT_LEDGER_INVARIANT instead of silent drift.
        List<CustomerDebt> debts = debtRepository.findByCustomerIdForUpdate(customer.getId());
        verifyInvariants(customer, command, debts, newPrincipal, newInterest, newPrepaid);

        DebtProjection projection = assembler.project(debts, newPrepaid,
                customer.getCreditLimit(), LocalDate.now(clock));
        customer.updateOverdueSince(projection.overdueSince());

        log.info("debt_ledger_append customerId={} type={} amount={} balanceAfter={} debtId={} actor={}",
                customer.getId(), command.entryType(), entry.getAmount().toPlainString(),
                balanceAfter.toPlainString(), command.debt() == null ? null : command.debt().getId(),
                entry.getCreatedBy());

        // NOTIF-01/02: the single place the alert rules are told a balance moved.
        //
        // Every money operation of Module 3 — sale, payment, opening balance, return credit,
        // write-off, interest accrual, and the waiver that delegates to write-off — must append
        // to this append-only ledger (D4). Hooking the chokepoint instead of each service is why
        // nothing can add debt without the shop being warned: a new operation gets the alert for
        // free, and there is no seventh place to forget.
        //
        // One operation may append several entries (a sale that spends store credit, then
        // creates debt), so this can fire more than once per transaction. That is harmless: the
        // listener is idempotent because debt_alert_states latches the first crossing, and the
        // second evaluation finds nothing new to report.
        events.publishEvent(new DebtBalanceChangedEvent(customer.getId(),
                command.entryType().name().toLowerCase()));
        return entry;
    }

    @Override
    @Transactional(readOnly = true)
    public DebtProjection project(Long customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        return assembler.project(debtRepository.findByCustomerIdOrderByIdAsc(customerId),
                customer.getDebtPrepaid(), customer.getCreditLimit(), LocalDate.now(clock));
    }

    private static void requireNonNegative(Customer customer, LedgerEntryCommand command,
                                           BigDecimal principal, BigDecimal interest,
                                           BigDecimal prepaid) {
        if (Money.isNegative(principal) || Money.isNegative(interest) || Money.isNegative(prepaid)) {
            throw invariant(customer, command, "a balance cache would go negative: principal="
                    + principal.toPlainString() + " interest=" + interest.toPlainString()
                    + " prepaid=" + prepaid.toPlainString());
        }
    }

    /** Invariants 1, 2, 5, 6 and 8 of TRD §5.8 / contracts §D. */
    private static void verifyInvariants(Customer customer, LedgerEntryCommand command,
                                         List<CustomerDebt> debts, BigDecimal cachedPrincipal,
                                         BigDecimal cachedInterest, BigDecimal cachedPrepaid) {
        BigDecimal principalSum = Money.ZERO;
        BigDecimal interestSum = Money.ZERO;
        for (CustomerDebt debt : debts) {
            if (debt.getStatus() == DebtStatus.OPEN) {
                principalSum = Money.of(principalSum.add(debt.getPrincipalRemaining()));
                interestSum = Money.of(interestSum.add(debt.getInterestRemaining()));
            }
            // 5: remainders stay inside their lifetime totals.
            if (Money.isNegative(debt.getPrincipalRemaining())
                    || debt.getPrincipalRemaining().compareTo(debt.getPrincipalAmount()) > 0
                    || Money.isNegative(debt.getInterestRemaining())
                    || debt.getInterestRemaining().compareTo(debt.getInterestAccrued()) > 0) {
                throw invariant(customer, command, "debt " + debt.getId() + " remainders are out of range");
            }
            // 8 (D18): SETTLED requires BOTH remainders at zero — zero principal with
            // interest still owed stays OPEN.
            if (debt.getStatus() == DebtStatus.SETTLED && !debt.isFullyPaid()) {
                throw invariant(customer, command, "debt " + debt.getId()
                        + " is SETTLED while it still owes interest=" + debt.getInterestRemaining()
                        + " principal=" + debt.getPrincipalRemaining());
            }
        }
        // 1 and 2: the caches are exactly the projection of the OPEN debts.
        if (cachedPrincipal.compareTo(principalSum) != 0) {
            throw invariant(customer, command, "debt_principal cache=" + cachedPrincipal.toPlainString()
                    + " but customer_debts sum to " + principalSum.toPlainString());
        }
        if (cachedInterest.compareTo(interestSum) != 0) {
            throw invariant(customer, command, "debt_interest cache=" + cachedInterest.toPlainString()
                    + " but customer_debts sum to " + interestSum.toPlainString());
        }
        // 6 (D6): credit can exist only while nothing is owed.
        if (Money.isPositive(cachedPrepaid)
                && (Money.isPositive(cachedPrincipal) || Money.isPositive(cachedInterest))) {
            throw invariant(customer, command, "debt_prepaid=" + cachedPrepaid.toPlainString()
                    + " while the customer still owes money");
        }
    }

    private static DebtLedgerInvariantException invariant(Customer customer, LedgerEntryCommand command,
                                                          String detail) {
        return new DebtLedgerInvariantException("Ledger invariant broken writing "
                + command.entryType() + " for customer " + customer.getId() + ": " + detail);
    }
}
