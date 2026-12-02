package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.DebtPaymentAllocationResponse;
import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtPaymentAllocation;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.persistence.PaymentMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step 5 — DEBT-03 (contracts §H row "Payments"): interest first, then principal, in FIFO
 * order, with one receipt, one allocation row per debt touched and exactly one {@code PAYMENT}
 * ledger entry (D2, D10).
 */
class DebtPaymentIntegrationTest extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    @Test
    @DisplayName("a payment pays interest before principal and stores the split on the receipt")
    void interestBeforePrincipal() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(customerId, debtId, "20000.00", LocalDate.of(2026, 2, 28));

        DebtPaymentResponse payment = pay(customerId, "500000.00", false);

        assertThat(payment.paymentRef()).startsWith("PAY-");
        assertThat(payment.amount()).isEqualByComparingTo("500000.00");
        assertThat(payment.interestPaid()).isEqualByComparingTo("20000.00");
        assertThat(payment.principalPaid()).isEqualByComparingTo("480000.00");
        assertThat(payment.prepaidAmount()).isEqualByComparingTo("0.00");
        assertThat(payment.method()).isEqualTo(PaymentMethod.CASH);
        assertThat(payment.isReversal()).isFalse();
        assertThat(payment.allocations()).singleElement().satisfies(a -> {
            assertThat(a.debtId()).isEqualTo(debtId);
            assertThat(a.interestPaid()).isEqualByComparingTo("20000.00");
            assertThat(a.principalPaid()).isEqualByComparingTo("480000.00");
        });

        CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt.getInterestAccrued()).isEqualByComparingTo("20000.00");
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("520000.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("520000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");

        DebtLedgerEntry entry = newestEntry(customerId);
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.PAYMENT);
        assertThat(entry.getAmount()).isEqualByComparingTo("-500000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("-480000.00");
        assertThat(entry.getInterestDelta()).isEqualByComparingTo("-20000.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("520000.00");
        assertThat(entry.getRefId()).isEqualTo(payment.id());
    }

    @Test
    @DisplayName("multi-debt FIFO: every debt's interest first, then principal oldest-due first")
    void multiDebtFifo() {
        Long customerId = customer(0, "2.00");
        Long older = openingBalance(customerId, "1000000.00", OPENED, LocalDate.of(2026, 1, 31));
        Long newer = openingBalance(customerId, "2000000.00", OPENED, LocalDate.of(2026, 2, 28));
        accrue(customerId, older, "20000.00", LocalDate.of(2026, 3, 1));
        accrue(customerId, newer, "40000.00", LocalDate.of(2026, 3, 1));

        // 20 000 + 40 000 interest, then 1 000 000 principal of the older debt, then 100 000 of the newer
        DebtPaymentResponse payment = pay(customerId, "1160000.00", false);

        assertThat(payment.interestPaid()).isEqualByComparingTo("60000.00");
        assertThat(payment.principalPaid()).isEqualByComparingTo("1100000.00");
        assertThat(payment.allocations()).extracting(DebtPaymentAllocationResponse::debtId)
                .containsExactly(older, newer);
        assertThat(payment.allocations().getFirst().principalPaid()).isEqualByComparingTo("1000000.00");
        assertThat(payment.allocations().getLast().principalPaid()).isEqualByComparingTo("100000.00");

        assertThat(debtRepository.findById(older).orElseThrow().getStatus()).isEqualTo(DebtStatus.SETTLED);
        CustomerDebt second = debtRepository.findById(newer).orElseThrow();
        assertThat(second.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(second.getPrincipalRemaining()).isEqualByComparingTo("1900000.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1900000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");

        List<DebtPaymentAllocation> stored = allocationRepository
                .findByPaymentIdOrderByIdAsc(payment.id());
        assertThat(stored).hasSize(2);
    }

    @Test
    @DisplayName("paying the exact outstanding amount settles the debt and empties the caches (D18)")
    void exactSettlement() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(customerId, debtId, "20000.00", LocalDate.of(2026, 2, 28));

        DebtPaymentResponse payment = pay(customerId, "1020000.00", false);

        assertThat(payment.prepaidAmount()).isEqualByComparingTo("0.00");
        CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.SETTLED);
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("0.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
        assertThat(newestEntry(customerId).getBalanceAfter()).isEqualByComparingTo("0.00");
        assertThat(cachedOverdueSince(customerId)).isNull();
    }

    @Test
    @DisplayName("partial interest only: a small payment never touches principal")
    void partialInterestOnly() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(customerId, debtId, "20000.00", LocalDate.of(2026, 2, 28));

        DebtPaymentResponse payment = pay(customerId, "5000.00", false);

        assertThat(payment.interestPaid()).isEqualByComparingTo("5000.00");
        assertThat(payment.principalPaid()).isEqualByComparingTo("0.00");
        CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("1000000.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("15000.00");
    }

    @Test
    @DisplayName("every receipt gets its own PAY- reference")
    void referencesAreUnique() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        String first = pay(customerId, "100000.00", false).paymentRef();
        String second = pay(customerId, "100000.00", false).paymentRef();

        assertThat(first).isNotEqualTo(second);
        assertThat(paymentRepository.findAll()).extracting("paymentRef").doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("a back-dated receipt keeps the date the operator entered")
    void backDatedReceipt() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        LocalDate yesterday = LocalDate.now().minusDays(1);

        DebtPaymentResponse payment = paymentService.record(
                new com.agrostore.debt.api.dto.CreatePaymentRequest(customerId, bd("100000.00"),
                        yesterday, PaymentMethod.TRANSFER, "chuyển khoản", false), key()).body();

        assertThat(payment.paidOn()).isEqualTo(yesterday);
        assertThat(payment.method()).isEqualTo(PaymentMethod.TRANSFER);
        assertThat(paymentService.findById(payment.id()).paidOn()).isEqualTo(yesterday);
    }

    private DebtLedgerEntry newestEntry(Long customerId) {
        return ledgerRepository.findFirstByCustomerIdOrderByIdDesc(customerId).orElseThrow();
    }
}
