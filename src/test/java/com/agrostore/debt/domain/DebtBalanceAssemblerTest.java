package com.agrostore.debt.domain;

import com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison;
import com.agrostore.debt.domain.DebtBalanceAssembler.DebtProjection;
import com.agrostore.debt.persistence.CustomerDebt;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static com.agrostore.debt.domain.DebtFixtures.bd;
import static com.agrostore.debt.domain.DebtFixtures.debt;
import static com.agrostore.debt.domain.DebtFixtures.debtWithInterest;
import static org.assertj.core.api.Assertions.assertThat;

/** DEBT-04 projection and the D5 reconcile comparison. */
class DebtBalanceAssemblerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 4, 15);
    private static final LocalDate LIMIT = LocalDate.of(2026, 1, 31);

    private final DebtBalanceAssembler assembler = new DebtBalanceAssembler();

    @Test
    @DisplayName("balance = principal + interest - store credit")
    void balanceDefinition() {
        CustomerDebt one = debtWithInterest(1L, "1000000.00", "50000.00", LIMIT);

        DebtProjection projection = assembler.project(List.of(one), bd("30000.00"),
                bd("5000000.00"), TODAY);

        assertThat(projection.principal()).isEqualByComparingTo("1000000.00");
        assertThat(projection.interest()).isEqualByComparingTo("50000.00");
        assertThat(projection.storeCredit()).isEqualByComparingTo("30000.00");
        assertThat(projection.balance()).isEqualByComparingTo("1020000.00");
        assertThat(projection.remainingCredit()).isEqualByComparingTo("3980000.00");
        assertThat(projection.openDebtCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("store credit with no debt reads as balance 0, never a negative balance (D6)")
    void creditOnlyIsNeverNegative() {
        DebtProjection projection = assembler.project(List.of(), bd("70000.00"),
                bd("1000000.00"), TODAY);

        assertThat(projection.balance()).isEqualByComparingTo("0.00");
        assertThat(projection.storeCredit()).isEqualByComparingTo("70000.00");
        assertThat(projection.openDebtCount()).isZero();
        assertThat(projection.oldestUnpaidDate()).isNull();
        assertThat(projection.overdueSince()).isNull();
        assertThat(projection.remainingCredit()).isEqualByComparingTo("1000000.00");
    }

    @Test
    @DisplayName("overdue amount, days overdue and overdue_since come from the oldest overdue debt")
    void overdueFigures() {
        CustomerDebt overdue = debtWithInterest(1L, "600000.00", "10000.00", LocalDate.of(2026, 3, 1));
        CustomerDebt notYetDue = debt(2L, "400000.00", LocalDate.of(2026, 5, 1));

        DebtProjection projection = assembler.project(List.of(notYetDue, overdue),
                bd("0.00"), bd("0.00"), TODAY);

        assertThat(projection.overdueAmount()).isEqualByComparingTo("610000.00");
        assertThat(projection.daysOverdue()).isEqualTo(45);
        assertThat(projection.overdueSince()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(projection.balance()).isEqualByComparingTo("1010000.00");
        assertThat(projection.openDebtCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("oldest unpaid date is the earliest opened_on still carrying a remainder")
    void oldestUnpaidDate() {
        CustomerDebt oldest = debt(1L, "100000.00", LocalDate.of(2026, 1, 5),
                LocalDate.of(2026, 2, 5), 31);
        CustomerDebt newer = debt(2L, "100000.00", LocalDate.of(2026, 2, 20),
                LocalDate.of(2026, 3, 20), 28);
        CustomerDebt settled = debt(3L, "100000.00", LocalDate.of(2025, 1, 1),
                LocalDate.of(2025, 2, 1), 31);
        settled.applyPrincipalPayment(bd("100000.00"));

        DebtProjection projection = assembler.project(List.of(newer, oldest, settled),
                bd("0.00"), bd("0.00"), TODAY);

        assertThat(projection.oldestUnpaidDate()).isEqualTo(LocalDate.of(2026, 1, 5));
        assertThat(projection.openDebtCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("caches matching the projection report no divergence")
    void reconcileAgrees() {
        CustomerDebt one = debtWithInterest(1L, "1000000.00", "50000.00", LIMIT);

        BalanceComparison comparison = assembler.compare(7L, bd("1000000.00"), bd("50000.00"),
                bd("0.00"), List.of(one));

        assertThat(comparison.diverged()).isFalse();
        assertThat(comparison.problems()).isEmpty();
        assertThat(comparison.cachedBalance()).isEqualByComparingTo("1050000.00");
        assertThat(comparison.projectedBalance()).isEqualByComparingTo("1050000.00");
    }

    @Test
    @DisplayName("a cache that drifted from customer_debts is reported, never repaired")
    void reconcileReportsDrift() {
        CustomerDebt one = debtWithInterest(1L, "1000000.00", "50000.00", LIMIT);

        BalanceComparison comparison = assembler.compare(7L, bd("900000.00"), bd("50000.00"),
                bd("0.00"), List.of(one));

        assertThat(comparison.diverged()).isTrue();
        assertThat(comparison.problems()).hasSize(1);
        assertThat(comparison.problems().get(0)).contains("debt_principal", "900000.00", "1000000.00");
        assertThat(comparison.projectedPrincipal()).isEqualByComparingTo("1000000.00");
    }

    @Test
    @DisplayName("store credit held while money is still owed breaks the D6 invariant")
    void reconcileCatchesCreditWithDebt() {
        CustomerDebt one = debt(1L, "1000000.00", LIMIT);

        BalanceComparison comparison = assembler.compare(7L, bd("1000000.00"), bd("0.00"),
                bd("70000.00"), List.of(one));

        assertThat(comparison.diverged()).isTrue();
        assertThat(comparison.problems()).anyMatch(p -> p.contains("debt_prepaid"));
    }
}
