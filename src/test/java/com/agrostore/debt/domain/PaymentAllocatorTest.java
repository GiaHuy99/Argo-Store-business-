package com.agrostore.debt.domain;

import com.agrostore.debt.domain.PaymentAllocator.AllocationResult;
import com.agrostore.debt.exception.PaymentExceedsDebtException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static com.agrostore.debt.domain.DebtFixtures.bd;
import static com.agrostore.debt.domain.DebtFixtures.debt;
import static com.agrostore.debt.domain.DebtFixtures.debtWithInterest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** DEBT-03 allocation: two passes, never interleaved, FIFO by (due_date, id) — D10. */
class PaymentAllocatorTest {

    private static final LocalDate OLD = LocalDate.of(2026, 1, 31);
    private static final LocalDate NEW = LocalDate.of(2026, 3, 31);

    private final PaymentAllocator allocator = new PaymentAllocator();

    @Test
    @DisplayName("pass 1 pays every debt's interest before pass 2 touches any principal")
    void interestFirstAcrossDebts() {
        CustomerDebt oldDebt = debtWithInterest(1L, "1000000.00", "50000.00", OLD);
        CustomerDebt newDebt = debtWithInterest(2L, "2000000.00", "30000.00", NEW);

        // 100,000 covers both interest remainders (80,000) and leaves 20,000 for principal
        AllocationResult result = allocator.allocate(List.of(newDebt, oldDebt), bd("100000.00"), false);

        assertThat(result.interestPaid()).isEqualByComparingTo("80000.00");
        assertThat(result.principalPaid()).isEqualByComparingTo("20000.00");
        assertThat(result.prepaid()).isEqualByComparingTo("0.00");
        assertThat(result.allocations()).hasSize(2);
        // the oldest debt is first and is the one whose principal was touched
        assertThat(result.allocations().get(0).debtId()).isEqualTo(1L);
        assertThat(result.allocations().get(0).interestPaid()).isEqualByComparingTo("50000.00");
        assertThat(result.allocations().get(0).principalPaid()).isEqualByComparingTo("20000.00");
        assertThat(result.allocations().get(1).debtId()).isEqualTo(2L);
        assertThat(result.allocations().get(1).interestPaid()).isEqualByComparingTo("30000.00");
        assertThat(result.allocations().get(1).principalPaid()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("FIFO order is due date first, then id")
    void fifoByDueDateThenId() {
        CustomerDebt sameDayLater = debt(9L, "100000.00", OLD);
        CustomerDebt sameDayEarlier = debt(4L, "100000.00", OLD);
        CustomerDebt later = debt(2L, "100000.00", NEW);

        AllocationResult result = allocator.allocate(
                List.of(later, sameDayLater, sameDayEarlier), bd("250000.00"), false);

        assertThat(result.allocations()).extracting(PaymentAllocator.Allocation::debtId)
                .containsExactly(4L, 9L, 2L);
        assertThat(result.allocations().get(2).principalPaid()).isEqualByComparingTo("50000.00");
    }

    @Test
    @DisplayName("an exact payment settles the debt and leaves no remainder")
    void exactSettlement() {
        CustomerDebt only = debtWithInterest(1L, "1500000.00", "45000.00", OLD);

        AllocationResult result = allocator.allocate(List.of(only), bd("1545000.00"), false);

        assertThat(result.interestPaid()).isEqualByComparingTo("45000.00");
        assertThat(result.principalPaid()).isEqualByComparingTo("1500000.00");
        assertThat(result.prepaid()).isEqualByComparingTo("0.00");
        assertThat(result.total()).isEqualByComparingTo("1545000.00");
    }

    @Test
    @DisplayName("a small payment pays interest only and never reaches principal")
    void partialInterestOnly() {
        CustomerDebt only = debtWithInterest(1L, "1000000.00", "50000.00", OLD);

        AllocationResult result = allocator.allocate(List.of(only), bd("20000.00"), false);

        assertThat(result.interestPaid()).isEqualByComparingTo("20000.00");
        assertThat(result.principalPaid()).isEqualByComparingTo("0.00");
        assertThat(result.allocations()).hasSize(1);
    }

    @Test
    @DisplayName("an overpayment is rejected unless the operator confirms the surplus")
    void overpayRejected() {
        CustomerDebt only = debt(1L, "100000.00", OLD);

        assertThatThrownBy(() -> allocator.allocate(List.of(only), bd("1000000.00"), false))
                .isInstanceOf(PaymentExceedsDebtException.class)
                .hasMessageContaining("900000");
    }

    @Test
    @DisplayName("a confirmed overpayment becomes store credit")
    void overpayBecomesStoreCredit() {
        CustomerDebt only = debtWithInterest(1L, "100000.00", "5000.00", OLD);

        AllocationResult result = allocator.allocate(List.of(only), bd("200000.00"), true);

        assertThat(result.interestPaid()).isEqualByComparingTo("5000.00");
        assertThat(result.principalPaid()).isEqualByComparingTo("100000.00");
        assertThat(result.prepaid()).isEqualByComparingTo("95000.00");
        assertThat(result.total()).isEqualByComparingTo("200000.00");
    }

    @Test
    @DisplayName("with no open debts the whole amount is store credit, or rejected")
    void emptyDebtList() {
        AllocationResult result = allocator.allocate(List.of(), bd("70000.00"), true);

        assertThat(result.allocations()).isEmpty();
        assertThat(result.prepaid()).isEqualByComparingTo("70000.00");
        assertThatThrownBy(() -> allocator.allocate(List.of(), bd("70000.00"), false))
                .isInstanceOf(PaymentExceedsDebtException.class);
    }

    @Test
    @DisplayName("applying the allocation settles a debt only when both remainders reach zero (D18)")
    void settledNeedsBothRemaindersAtZero() {
        CustomerDebt only = debtWithInterest(1L, "100000.00", "5000.00", OLD);

        only.applyPrincipalPayment(bd("100000.00"));
        assertThat(only.getStatus()).isEqualTo(DebtStatus.OPEN);

        only.applyInterestPayment(bd("5000.00"));
        assertThat(only.getStatus()).isEqualTo(DebtStatus.SETTLED);
    }
}
