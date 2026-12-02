package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison;
import com.agrostore.debt.exception.PaymentExceedsDebtException;
import com.agrostore.debt.exception.PrepaidAlreadyConsumedException;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Step 5 — store credit (contracts §H row "Store credit", D6 / D10 / D17): a surplus is
 * only accepted when the operator confirms it, is held as credit instead of a negative
 * balance, is spent by the next sale, and cannot be reversed once it is gone.
 */
class StoreCreditIT extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    @Test
    @DisplayName("overpaying without allowPrepayment → 400 PAYMENT_EXCEEDS_DEBT, nothing written")
    void overpayRejectedByDefault() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        long paymentsBefore = count("debt_payments");

        assertThatThrownBy(() -> pay(customerId, "1500000.00", false))
                .isInstanceOf(PaymentExceedsDebtException.class)
                .satisfies(e -> assertThat(((PaymentExceedsDebtException) e).getCode())
                        .isEqualTo("PAYMENT_EXCEEDS_DEBT"));

        assertThat(count("debt_payments")).isEqualTo(paymentsBefore);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("overpaying with allowPrepayment stores the surplus as credit and balance = 0 (D6)")
    void overpayStoredAsCredit() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        DebtPaymentResponse payment = pay(customerId, "1070000.00", true);

        assertThat(payment.principalPaid()).isEqualByComparingTo("1000000.00");
        assertThat(payment.prepaidAmount()).isEqualByComparingTo("70000.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("70000.00");
        // §F / D6: the customer never reads as owing a negative amount — the DEBT-04
        // projection clamps at zero and reports the credit separately.
        assertThat(ledgerService.project(customerId).balance()).isEqualByComparingTo("0.00");
        assertThat(ledgerService.project(customerId).storeCredit()).isEqualByComparingTo("70000.00");

        // D6: prepaid > 0 implies nothing is owed — the reconcile view must see no problem.
        BalanceComparison comparison = reconcileService.compareCustomer(customerId);
        assertThat(comparison.diverged()).isFalse();
    }

    @Test
    @DisplayName("the next sale spends the credit first: PREPAID_APPLIED + SALE_DEBT sum to the sale total (D17)")
    void nextSaleSpendsCreditFirst() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        pay(customerId, "1070000.00", true);
        List<Long> f = fertilizer(3);

        SaleTransactionResponse sale = saleService.create(new CreateSaleRequest(
                List.of(line(f.get(0), f.get(2), "100")), customerId, bd("0"), null, null, null));

        assertThat(sale.prepaidApplied()).isEqualByComparingTo("70000.00");
        assertThat(sale.debtAmount()).isEqualByComparingTo("1930000.00");
        assertThat(sale.prepaidApplied().add(sale.amountPaid()).add(sale.debtAmount()))
                .isEqualByComparingTo(sale.totalAmount());
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1930000.00");
    }

    @Test
    @DisplayName("credit larger than the sale leaves no debt and is never paid out as cash")
    void creditLargerThanSale() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        pay(customerId, "4000000.00", true);
        List<Long> f = fertilizer(3);

        SaleTransactionResponse sale = saleService.create(new CreateSaleRequest(
                List.of(line(f.get(0), f.get(2), "100")), customerId, null, null, null, null));

        assertThat(sale.prepaidApplied()).isEqualByComparingTo("2000000.00");
        assertThat(sale.amountPaid()).isEqualByComparingTo("0.00");
        assertThat(sale.debtAmount()).isEqualByComparingTo("0.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("1000000.00");
        assertThat(debtRepository.findOpenFifo(customerId)).isEmpty();
    }

    @Test
    @DisplayName("reversing a payment whose credit has been spent → 422 PREPAID_ALREADY_CONSUMED")
    void reversalAfterCreditSpent() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        DebtPaymentResponse payment = pay(customerId, "1070000.00", true);
        List<Long> f = fertilizer(3);
        saleService.create(new CreateSaleRequest(List.of(line(f.get(0), f.get(2), "100")),
                customerId, bd("0"), null, null, null));
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");

        assertThatThrownBy(() -> paymentService.reverse(payment.id(),
                new ReversePaymentRequest("nhập sai"), key()))
                .isInstanceOf(PrepaidAlreadyConsumedException.class)
                .satisfies(e -> assertThat(((PrepaidAlreadyConsumedException) e).getCode())
                        .isEqualTo("PREPAID_ALREADY_CONSUMED"));

        assertThat(paymentService.findById(payment.id()).reversedById()).isNull();
    }

    @Test
    @DisplayName("a payment that is nothing but surplus still writes one PAYMENT entry")
    void pureSurplusPayment() {
        Long customerId = customer(0, "2.00");

        DebtPaymentResponse payment = pay(customerId, "500000.00", true);

        assertThat(payment.allocations()).isEmpty();
        assertThat(payment.prepaidAmount()).isEqualByComparingTo("500000.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("500000.00");
        assertThat(ledgerRepository.findByCustomerIdOrderByIdAsc(customerId))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.getEntryType()).isEqualTo(DebtEntryType.PAYMENT);
                    assertThat(e.getPrepaidDelta()).isEqualByComparingTo("500000.00");
                    assertThat(e.getAmount()).isEqualByComparingTo("-500000.00");
                    assertThat(e.getBalanceAfter()).isEqualByComparingTo("-500000.00");
                });
    }
}
