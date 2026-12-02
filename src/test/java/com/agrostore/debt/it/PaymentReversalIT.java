package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.debt.exception.CannotReverseReversalException;
import com.agrostore.debt.exception.PaymentAlreadyReversedException;
import com.agrostore.debt.exception.PaymentNotFoundException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Step 5 — DEBT-07 (contracts §H row "Reversal", D11): a reversal replays the stored
 * allocations exactly, re-opens settled debts, leaves {@code last_accrual_date} alone, and
 * can happen only once.
 */
class PaymentReversalIT extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);
    private static final LocalDate ACCRUED_UP_TO = LocalDate.of(2026, 2, 28);

    @Test
    @DisplayName("a reversal restores exactly the stored allocations and re-opens the settled debt")
    void restoresStoredAllocations() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(customerId, debtId, "20000.00", ACCRUED_UP_TO);
        DebtPaymentResponse payment = pay(customerId, "1020000.00", false);
        assertThat(debtRepository.findById(debtId).orElseThrow().getStatus())
                .isEqualTo(DebtStatus.SETTLED);

        DebtPaymentResponse reversal = paymentService.reverse(payment.id(),
                new ReversePaymentRequest("thu nhầm khách"), key()).body();

        assertThat(reversal.isReversal()).isTrue();
        assertThat(reversal.reversalOfId()).isEqualTo(payment.id());
        assertThat(reversal.amount()).isEqualByComparingTo("1020000.00");
        assertThat(reversal.interestPaid()).isEqualByComparingTo("20000.00");
        assertThat(reversal.principalPaid()).isEqualByComparingTo("1000000.00");
        assertThat(reversal.allocations()).singleElement().satisfies(a -> {
            assertThat(a.debtId()).isEqualTo(debtId);
            assertThat(a.interestPaid()).isEqualByComparingTo("20000.00");
            assertThat(a.principalPaid()).isEqualByComparingTo("1000000.00");
        });
        assertThat(paymentService.findById(payment.id()).reversedById()).isEqualTo(reversal.id());

        CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("1000000.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("20000.00");
        assertThat(debt.getInterestAccrued()).isEqualByComparingTo("20000.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("20000.00");

        DebtLedgerEntry entry = ledgerRepository.findFirstByCustomerIdOrderByIdDesc(customerId)
                .orElseThrow();
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.PAYMENT_REVERSAL);
        assertThat(entry.getAmount()).isEqualByComparingTo("1020000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("1000000.00");
        assertThat(entry.getInterestDelta()).isEqualByComparingTo("20000.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("1020000.00");
    }

    @Test
    @DisplayName("a reversal does not rewind last_accrual_date (D11)")
    void watermarkNotRewound() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(customerId, debtId, "20000.00", ACCRUED_UP_TO);
        DebtPaymentResponse payment = pay(customerId, "1020000.00", false);

        paymentService.reverse(payment.id(), new ReversePaymentRequest("thu nhầm"), key());

        assertThat(debtRepository.findById(debtId).orElseThrow().getLastAccrualDate())
                .isEqualTo(ACCRUED_UP_TO);
    }

    @Test
    @DisplayName("a payment can be reversed at most once → 422 PAYMENT_ALREADY_REVERSED")
    void secondReversalRejected() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        DebtPaymentResponse payment = pay(customerId, "400000.00", false);
        paymentService.reverse(payment.id(), new ReversePaymentRequest("lần 1"), key());

        assertThatThrownBy(() -> paymentService.reverse(payment.id(),
                new ReversePaymentRequest("lần 2"), key()))
                .isInstanceOf(PaymentAlreadyReversedException.class)
                .satisfies(e -> assertThat(((PaymentAlreadyReversedException) e).getCode())
                        .isEqualTo("PAYMENT_ALREADY_REVERSED"));
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
    }

    @Test
    @DisplayName("a reversal itself cannot be reversed → 422 CANNOT_REVERSE_REVERSAL")
    void reversalOfReversalRejected() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        DebtPaymentResponse payment = pay(customerId, "400000.00", false);
        DebtPaymentResponse reversal = paymentService.reverse(payment.id(),
                new ReversePaymentRequest("lần 1"), key()).body();

        assertThatThrownBy(() -> paymentService.reverse(reversal.id(),
                new ReversePaymentRequest("huỷ phiếu huỷ"), key()))
                .isInstanceOf(CannotReverseReversalException.class)
                .satisfies(e -> assertThat(((CannotReverseReversalException) e).getCode())
                        .isEqualTo("CANNOT_REVERSE_REVERSAL"));
    }

    @Test
    @DisplayName("reversing an unknown payment → 404")
    void unknownPayment() {
        assertThatThrownBy(() -> paymentService.reverse(9_999_999L,
                new ReversePaymentRequest("không có"), key()))
                .isInstanceOf(PaymentNotFoundException.class);
    }
}
