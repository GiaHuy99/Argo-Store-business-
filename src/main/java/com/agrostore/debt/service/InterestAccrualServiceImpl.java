package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.DebtBalanceAssembler;
import com.agrostore.debt.domain.DebtBalanceAssembler.DebtProjection;
import com.agrostore.debt.domain.InterestCalculator;
import com.agrostore.debt.domain.InterestCalculator.AccrualResult;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.domain.WaivedDays;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.InterestWaiver;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.InterestWaiverRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * DEBT-06 interest accrual (D7, D8, D9, D13, D19).
 *
 * <p>One transaction per customer (D13): the scheduler calls this method once per customer
 * id, so a failure on one customer rolls back only that customer's work and a long run
 * never holds a lock while the counter is busy.
 *
 * <p>The sequence is the house recipe: lock the customer, read {@code customer_debts} with
 * a locking read, let the pure {@link InterestCalculator} decide, mutate the debt, then
 * write through {@link IDebtLedgerService#append} — the single ledger writer.
 */
@Service
public class InterestAccrualServiceImpl implements IInterestAccrualService {

    private static final Logger log = LoggerFactory.getLogger(InterestAccrualServiceImpl.class);

    private final IDebtLedgerService ledgerService;
    private final CustomerDebtRepository debtRepository;
    private final InterestWaiverRepository waiverRepository;
    private final InterestCalculator calculator;
    private final DebtBalanceAssembler assembler;

    public InterestAccrualServiceImpl(IDebtLedgerService ledgerService,
                                      CustomerDebtRepository debtRepository,
                                      InterestWaiverRepository waiverRepository,
                                      InterestCalculator calculator,
                                      DebtBalanceAssembler assembler) {
        this.ledgerService = ledgerService;
        this.debtRepository = debtRepository;
        this.waiverRepository = waiverRepository;
        this.calculator = calculator;
        this.assembler = assembler;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public CustomerAccrual accrueForCustomer(Long customerId, LocalDate today) {
        Customer customer = ledgerService.lockCustomerForDebtWrite(customerId);
        List<CustomerDebt> debts = debtRepository.findAccruableForUpdate(customerId, today);

        // D7: the rate is read live from the customer at accrual time, so a rate change
        // applies forward only; each entry stores the rate it used, so no past entry is
        // ever recalculated.
        BigDecimal rate = customer.getDebtInterestRate() == null
                ? BigDecimal.ZERO
                : customer.getDebtInterestRate();

        List<InterestWaiver> waivers = debts.isEmpty()
                ? List.of()
                : waiverRepository.findCovering(customerId, earliestAccrualStart(debts, today), today);

        int entriesWritten = 0;
        BigDecimal charged = Money.ZERO;
        BigDecimal waived = Money.ZERO;
        for (CustomerDebt debt : debts) {
            List<InterestWaiver> applicable = WaiverCoverage.applicableTo(waivers, debt);
            WaivedDays waivedDays = WaiverCoverage.waivedDays(applicable);
            // Captured before the debt is touched: advancing the watermark below would make
            // the run's own day range unrecoverable, and the waiver attribution needs it.
            LocalDate chargedFrom = InterestCalculator.accrualStart(debt, today).orElse(null);
            AccrualResult result = calculator.accrue(debt, rate, waivedDays, today);

            if (Money.isPositive(result.interest())) {
                debt.accrueInterest(result.interest(), result.upTo());
                ledgerService.append(LedgerEntryCommand.interestAccrued(customer, debt,
                        result.interest(), rate, result.days(), result.upTo().atStartOfDay(),
                        "Lãi " + result.days() + " ngày"));
                entriesWritten++;
                charged = Money.of(charged.add(result.interest()));
            } else {
                // D8: the watermark advances even when the interest rounds to zero (or the
                // whole range was waived), so the job stays idempotent and never re-charges.
                debt.markAccrualUpTo(result.upTo());
            }
            if (Money.isPositive(result.waivedAmount()) && chargedFrom != null) {
                attributeForgone(applicable, result.waivedAmount(), chargedFrom, today);
                waived = Money.of(waived.add(result.waivedAmount()));
            }
        }

        // overdue_since moves even for a customer who accrued nothing (a debt that just
        // passed its due date), so DEBT-11 stays correct without a second job.
        DebtProjection projection = assembler.project(
                debtRepository.findByCustomerIdForUpdate(customerId), customer.getDebtPrepaid(),
                customer.getCreditLimit(), today);
        customer.updateOverdueSince(projection.overdueSince());

        if (!debts.isEmpty()) {
            log.info("interest_accrual_customer customerId={} today={} debts={} entries={} "
                            + "charged={} waived={}", customerId, today, debts.size(), entriesWritten,
                    charged.toPlainString(), waived.toPlainString());
        }
        return new CustomerAccrual(customerId, debts.size(), entriesWritten, charged, waived);
    }

    /** The earliest day any of these debts can charge — the window the waiver query needs. */
    private static LocalDate earliestAccrualStart(List<CustomerDebt> debts, LocalDate today) {
        LocalDate earliest = today;
        for (CustomerDebt debt : debts) {
            Optional<LocalDate> start = InterestCalculator.accrualStart(debt, today);
            if (start.isPresent() && start.get().isBefore(earliest)) {
                earliest = start.get();
            }
        }
        return earliest;
    }

    /**
     * D19: the job adds what it skipped to the covering waivers' {@code interest_forgone} —
     * no ledger entry, because no balance moved.
     *
     * <p>A day is owned by the lowest-id waiver covering it, so overlapping waivers never
     * both claim the same money. The amount is split in proportion to the days each row owns
     * and the rounding residue goes to the last row, so the parts always sum to exactly what
     * the calculator reported skipped.
     */
    private static void attributeForgone(List<InterestWaiver> applicable, BigDecimal skipped,
                                         LocalDate chargedFrom, LocalDate today) {
        if (applicable.isEmpty()) {
            return;
        }
        Map<InterestWaiver, Long> owned = WaiverCoverage.ownedDays(applicable, chargedFrom, today);
        long totalDays = owned.values().stream().mapToLong(Long::longValue).sum();
        if (totalDays == 0) {
            return;
        }
        BigDecimal distributed = Money.ZERO;
        int remaining = owned.size();
        for (Map.Entry<InterestWaiver, Long> entry : owned.entrySet()) {
            remaining--;
            BigDecimal share = remaining == 0
                    ? Money.of(skipped.subtract(distributed))
                    : skipped.multiply(BigDecimal.valueOf(entry.getValue()))
                            .divide(BigDecimal.valueOf(totalDays), 2, RoundingMode.HALF_UP);
            entry.getKey().accumulateForgone(share);
            distributed = Money.of(distributed.add(share));
        }
    }
}
