package com.agrostore.debt.it;

import com.agrostore.customers.api.dto.CustomerRequest;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.customers.service.ICustomerService;
import com.agrostore.debt.api.dto.CreatePaymentRequest;
import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.DebtLedgerRepository;
import com.agrostore.debt.repository.DebtPaymentAllocationRepository;
import com.agrostore.debt.repository.DebtPaymentRepository;
import com.agrostore.debt.repository.InterestWaiverRepository;
import com.agrostore.debt.service.IDebtLedgerService;
import com.agrostore.debt.service.IDebtPaymentService;
import com.agrostore.debt.service.IDebtReconcileService;
import com.agrostore.debt.service.DebtInterestScheduler;
import com.agrostore.debt.service.IDebtReturnService;
import com.agrostore.debt.service.IDebtWriteOffService;
import com.agrostore.debt.service.IInterestAccrualService;
import com.agrostore.debt.service.IInterestWaiverService;
import com.agrostore.debt.service.IOpeningBalanceService;
import com.agrostore.inventory.it.InventoryIntegrationTestBase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Debt integration tests run against the same throw-away MySQL container and the same
 * cached Spring context as the inventory suite (so Flyway runs V1…V13 once and Hibernate
 * validates the V13 schema). Inherits the no-Docker gate from the parent, so these classes
 * skip cleanly instead of failing when no daemon is present.
 */
public abstract class DebtIntegrationTestBase extends InventoryIntegrationTestBase {

    /** customers.phone is UNIQUE, so every fixture needs its own. */
    private static final AtomicLong PHONE_SEQUENCE = new AtomicLong(10_000_000L);

    @Autowired protected ICustomerService customerService;
    @Autowired protected CustomerRepository customerRepository;
    @Autowired protected CustomerDebtRepository debtRepository;
    @Autowired protected DebtLedgerRepository ledgerRepository;
    @Autowired protected IDebtLedgerService ledgerService;
    @Autowired protected IDebtReconcileService reconcileService;
    @Autowired protected IDebtPaymentService paymentService;
    @Autowired protected IOpeningBalanceService openingBalanceService;
    @Autowired protected DebtPaymentRepository paymentRepository;
    @Autowired protected DebtPaymentAllocationRepository allocationRepository;
    @Autowired protected IInterestAccrualService accrualService;
    @Autowired protected DebtInterestScheduler interestScheduler;
    @Autowired protected InterestWaiverRepository waiverRepository;
    @Autowired protected IDebtWriteOffService writeOffService;
    @Autowired protected IInterestWaiverService waiverService;
    @Autowired protected IDebtReturnService debtReturnService;
    @Autowired protected TransactionTemplate transactions;
    /**
     * The same {@link Clock} bean the production code uses. Any fixture that seeds a date must
     * take it from here and never from a database-side {@code CURDATE()}/{@code NOW()}: the
     * MySQL container runs in UTC while the application clock is the machine's zone, so in
     * {@code Asia/Ho_Chi_Minh} (UTC+7) the two disagree by a day between 00:00 and 07:00 local
     * and every day-counting assertion is off by one. That failed only on the shop's own
     * machine in the morning and stayed green on GitHub's UTC runners.
     */
    @Autowired protected Clock clock;

    /** A customer with an explicit grace period — never a silent 30 (D7). */
    protected Long customer(int graceDays, String monthlyRatePercent) {
        return customer(graceDays, monthlyRatePercent, "100000000.00");
    }

    /** DEBT-05: the same, with an explicit credit limit. */
    protected Long customer(int graceDays, String monthlyRatePercent, String creditLimit) {
        return customerService.create(new CustomerRequest(
                "IT " + UUID.randomUUID().toString().substring(0, 8),
                phone(), null, bd(creditLimit), bd(monthlyRatePercent),
                graceDays, null, Boolean.TRUE)).id();
    }

    /**
     * Puts store credit on a customer through the real ledger path (D6: only possible while
     * nothing is owed), so a test can exercise the "spend credit first" rule (D17).
     */
    protected void storeCredit(Long customerId, String amount) {
        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            return ledgerService.append(com.agrostore.debt.service.LedgerEntryCommand.payment(
                    locked, BigDecimal.ZERO, BigDecimal.ZERO, bd(amount), null, null,
                    "IT store credit"));
        });
    }

    /** Today according to the application's clock — the only "today" a fixture may use. */
    protected LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Now according to the application's clock, for the audit columns of a SQL-seeded row. */
    protected LocalDateTime nowFromClock() {
        return LocalDateTime.now(clock);
    }

    protected static String phone() {
        return String.format("09%08d", PHONE_SEQUENCE.incrementAndGet());
    }

    /** Creates an OPEN debt and its ledger entry through the real write path. */
    protected Long openingBalance(Long customerId, String principal, LocalDate openedOn,
                                  LocalDate dueDate) {
        return transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.save(new CustomerDebt(locked,
                    DebtOriginType.OPENING_BALANCE, null, bd(principal), openedOn, dueDate, 0));
            ledgerService.append(com.agrostore.debt.service.LedgerEntryCommand.openingBalance(
                    locked, debt, bd(principal), openedOn.atStartOfDay(), "IT opening balance"));
            return debt.getId();
        });
    }

    /** Accrues interest on a debt through the real write path, so the caches move with it. */
    protected void accrue(Long customerId, Long debtId, String amount, LocalDate upTo) {
        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.accrueInterest(bd(amount), upTo);
            return ledgerService.append(com.agrostore.debt.service.LedgerEntryCommand.interestAccrued(
                    locked, debt, bd(amount), bd("2.00"), 1, upTo.atStartOfDay(), "IT accrual"));
        });
    }

    /**
     * Forgives principal through the real write path (DEBT-12's builder from step 1-3), the
     * only way to reach {@code principal_remaining = 0} while interest is still owed (D18).
     */
    protected void forgivePrincipal(Long customerId, Long debtId, String amount) {
        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.forgivePrincipal(bd(amount));
            return ledgerService.append(com.agrostore.debt.service.LedgerEntryCommand.writeOff(
                    locked, debt, bd(amount), BigDecimal.ZERO, LocalDate.now().atStartOfDay(),
                    "IT forgive principal"));
        });
    }

    /** Every INTEREST_ACCRUED entry of one debt, oldest first. */
    protected java.util.List<com.agrostore.debt.persistence.DebtLedgerEntry> accrualEntries(Long debtId) {
        return ledgerRepository.findByDebtIdAndEntryTypeOrderByIdAsc(debtId,
                com.agrostore.debt.persistence.DebtEntryType.INTEREST_ACCRUED);
    }

    protected CustomerDebt debt(Long debtId) {
        return debtRepository.findById(debtId).orElseThrow();
    }

    protected void setMonthlyRate(Long customerId, String ratePercent) {
        jdbc.update("UPDATE customers SET debt_interest_rate = ? WHERE id = ?",
                new BigDecimal(ratePercent), customerId);
    }

    protected DebtPaymentResponse pay(Long customerId, String amount, boolean allowPrepayment) {
        return paymentService.record(new CreatePaymentRequest(customerId, bd(amount), null, null,
                "IT payment", allowPrepayment), key()).body();
    }

    /** Runs {@code work} inside one transaction with the customer locked, as production does. */
    protected <T> T underCustomerLock(Long customerId, Function<Customer, T> work) {
        return transactions.execute(status -> work.apply(
                ledgerService.lockCustomerForDebtWrite(customerId)));
    }

    /**
     * HIGH-3 made {@code /debt/reconcile} paged, so a test that wants "every divergence in the
     * shared container" walks the pages instead of asking for an unbounded list.
     */
    protected java.util.List<com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison>
            allDivergences() {
        java.util.List<com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison> all =
                new java.util.ArrayList<>();
        for (int page = 0; page < 200; page++) {
            var slice = reconcileService.findDivergences(
                    org.springframework.data.domain.PageRequest.of(page, 500));
            all.addAll(slice);
            if (reconcileCandidatesExhausted(page)) {
                break;
            }
        }
        return all;
    }

    private boolean reconcileCandidatesExhausted(int page) {
        return debtRepository.findReconcileCandidates(
                org.springframework.data.domain.PageRequest.of(page + 1, 500)).isEmpty();
    }

    protected BigDecimal cachedPrincipal(Long customerId) {
        return customerRepository.findById(customerId).orElseThrow().getDebtPrincipal();
    }

    protected BigDecimal cachedInterest(Long customerId) {
        return customerRepository.findById(customerId).orElseThrow().getDebtInterest();
    }

    protected BigDecimal cachedPrepaid(Long customerId) {
        return customerRepository.findById(customerId).orElseThrow().getDebtPrepaid();
    }

    protected LocalDate cachedOverdueSince(Long customerId) {
        return customerRepository.findById(customerId).orElseThrow().getOverdueSince();
    }
}
