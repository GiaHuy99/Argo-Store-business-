package com.agrostore.debt.it;

import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.service.DebtInterestScheduler;
import com.agrostore.debt.service.IInterestAccrualService.CustomerAccrual;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DEBT-06, STEP 6: the nightly accrual job (D7, D8, D9, D13).
 *
 * <p>Every test passes {@code today} explicitly, which is what the fixed-clock requirement
 * buys: the scheduler reads {@code LocalDate.now(clock)} in {@code Asia/Ho_Chi_Minh} once
 * and hands that day down, so moving the clock and passing a day are the same thing — see
 * {@code DebtInterestSchedulerTest} for the clock itself.
 */
class InterestAccrualIT extends DebtIntegrationTestBase {

    private static final LocalDate FEB_28 = LocalDate.of(2026, 2, 28);
    private static final LocalDate MAR_31 = LocalDate.of(2026, 3, 31);

    @Test
    @DisplayName("D8: the job twice in one day charges once; a whole March is exactly the monthly rate")
    void twiceInOneDayChargesOnce() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", FEB_28.minusDays(10), FEB_28);

        CustomerAccrual first = accrualService.accrueForCustomer(customerId, MAR_31);
        CustomerAccrual second = accrualService.accrueForCustomer(customerId, MAR_31);

        assertThat(first.entriesWritten()).isEqualTo(1);
        assertThat(first.interestCharged()).isEqualByComparingTo("20000.00");
        assertThat(second.debtsProcessed()).isZero();
        assertThat(second.entriesWritten()).isZero();

        List<DebtLedgerEntry> entries = accrualEntries(debtId);
        assertThat(entries).hasSize(1);
        assertThat(entries.getFirst().getInterestDelta()).isEqualByComparingTo("20000.00");
        assertThat(entries.getFirst().getRateApplied()).isEqualByComparingTo("2.00");
        assertThat(entries.getFirst().getDaysAccrued()).isEqualTo(31);
        assertThat(debt(debtId).getLastAccrualDate()).isEqualTo(MAR_31);
        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("20000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("20000.00");
    }

    @Test
    @DisplayName("D8: five days of downtime charge five days once, in one entry")
    void fiveDaysOfDowntime() {
        Long customerId = customer(0, "2.00");
        LocalDate due = LocalDate.of(2026, 3, 10);
        LocalDate today = LocalDate.of(2026, 3, 15);
        Long debtId = openingBalance(customerId, "1000000.00", due.minusDays(1), due);

        CustomerAccrual run = accrualService.accrueForCustomer(customerId, today);

        // 1 000 000 x 2 % x 5 / 31 = 3 225.806… → 3 225.81, rounded once per (debt, run)
        assertThat(run.interestCharged()).isEqualByComparingTo("3225.81");
        assertThat(accrualEntries(debtId)).hasSize(1);
        assertThat(accrualEntries(debtId).getFirst().getDaysAccrued()).isEqualTo(5);
        assertThat(debt(debtId).getLastAccrualDate()).isEqualTo(today);

        assertThat(accrualService.accrueForCustomer(customerId, today).entriesWritten()).isZero();
        assertThat(accrualEntries(debtId)).hasSize(1);
    }

    @Test
    @DisplayName("D7: a debt inside its grace period accrues nothing and keeps a null watermark")
    void insideGracePeriodAccruesNothing() {
        Long customerId = customer(30, "2.00");
        LocalDate opened = LocalDate.of(2026, 3, 1);
        Long debtId = openingBalance(customerId, "1000000.00", opened, opened.plusDays(30));

        CustomerAccrual run = accrualService.accrueForCustomer(customerId, LocalDate.of(2026, 3, 20));

        assertThat(run.debtsProcessed()).isZero();
        assertThat(accrualEntries(debtId)).isEmpty();
        assertThat(debt(debtId).getLastAccrualDate()).isNull();
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("D18: a zero-principal debt accrues nothing, keeps its unpaid interest and stays OPEN")
    void zeroPrincipalKeepsItsInterest() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", FEB_28.minusDays(10), FEB_28);
        accrualService.accrueForCustomer(customerId, MAR_31);
        forgivePrincipal(customerId, debtId, "1000000.00");

        CustomerAccrual run = accrualService.accrueForCustomer(customerId, MAR_31.plusMonths(1));

        assertThat(run.entriesWritten()).isZero();
        assertThat(run.interestCharged()).isEqualByComparingTo("0.00");
        CustomerDebt debt = debt(debtId);
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("20000.00");
        assertThat(debt.getInterestAccrued()).isEqualByComparingTo("20000.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        // D8: the watermark still advanced, so the next run does not try again.
        assertThat(debt.getLastAccrualDate()).isEqualTo(MAR_31.plusMonths(1));
        assertThat(accrualEntries(debtId)).hasSize(1);

        // Still collectable: paying the interest settles it.
        pay(customerId, "20000.00", false);
        assertThat(debt(debtId).getStatus()).isEqualTo(DebtStatus.SETTLED);
    }

    @Test
    @DisplayName("D13: one customer failing does not roll back or stop the others")
    void oneFailingCustomerDoesNotRollBackTheRest() {
        Long ok1 = customer(0, "2.00");
        Long broken = customer(0, "2.00");
        Long ok2 = customer(0, "2.00");
        Long debt1 = openingBalance(ok1, "1000000.00", FEB_28.minusDays(5), FEB_28);
        Long brokenDebt = openingBalance(broken, "1000000.00", FEB_28.minusDays(5), FEB_28);
        Long debt2 = openingBalance(ok2, "1000000.00", FEB_28.minusDays(5), FEB_28);

        // Seed a cache divergence on one customer only: its append will break invariant 2
        // (TRD §5.8) and roll that customer's transaction back.
        jdbc.update("UPDATE customers SET debt_interest = debt_interest + 1 WHERE id = ?", broken);

        // MEDIUM-10: scoped to this test's own three customers. runFor(today) accrues every
        // customer in the shared container — including other classes' fixtures, whose
        // watermarks it would silently advance — which is also why this used to assert
        // "failed() >= 1" instead of the real number.
        DebtInterestScheduler.RunSummary summary =
                interestScheduler.runFor(MAR_31, List.of(ok1, broken, ok2));

        assertThat(summary.today()).isEqualTo(MAR_31);
        assertThat(summary.customersConsidered()).isEqualTo(3);
        assertThat(summary.succeeded()).isEqualTo(2);
        assertThat(summary.failed()).isEqualTo(1);
        assertThat(accrualEntries(debt1)).hasSize(1);
        assertThat(accrualEntries(debt2)).hasSize(1);
        assertThat(accrualEntries(brokenDebt)).isEmpty();
        assertThat(debt(brokenDebt).getLastAccrualDate()).isNull();
        assertThat(debt(brokenDebt).getInterestRemaining()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("D7: a rate change applies forward only — the earlier entry is never recalculated")
    void rateChangesApplyForwardOnly() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", FEB_28.minusDays(5), FEB_28);

        accrualService.accrueForCustomer(customerId, MAR_31);
        setMonthlyRate(customerId, "4.00");
        accrualService.accrueForCustomer(customerId, LocalDate.of(2026, 4, 30));

        List<DebtLedgerEntry> entries = accrualEntries(debtId);
        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).getInterestDelta()).isEqualByComparingTo("20000.00");
        assertThat(entries.get(0).getRateApplied()).isEqualByComparingTo("2.00");
        assertThat(entries.get(1).getInterestDelta()).isEqualByComparingTo("40000.00");
        assertThat(entries.get(1).getRateApplied()).isEqualByComparingTo("4.00");
        assertThat(entries.get(1).getDaysAccrued()).isEqualTo(30);
        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("60000.00");
    }

    @Test
    @DisplayName("overdue_since is set by the run even for a customer who accrues nothing")
    void overdueSinceMovesWithTheRun() {
        Long customerId = customer(0, "0.00");
        LocalDate due = LocalDate.of(2026, 5, 10);
        openingBalance(customerId, "500000.00", due.minusDays(1), due);

        accrualService.accrueForCustomer(customerId, due.plusDays(3));

        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedOverdueSince(customerId)).isEqualTo(due);
    }
}
