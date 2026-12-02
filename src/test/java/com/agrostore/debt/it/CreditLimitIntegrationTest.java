package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.CreditCheckResponse;
import com.agrostore.debt.exception.CreditOverrideReasonRequiredException;
import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.SalePreviewResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.persistence.SaleTransaction;
import com.agrostore.inventory.repository.SaleTransactionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Step 4 — DEBT-05 (contracts §H row "Credit limit"): the preview warns, the confirm
 * demands a reason, and a preview never fails because of stock or the limit (D10 of INV-06).
 */
class CreditLimitIntegrationTest extends DebtIntegrationTestBase {

    @Autowired private SaleTransactionRepository saleTransactionRepository;

    private CreateSaleRequest request(List<Long> f, String qty, Long customerId,
                                      String amountPaid, String reason) {
        return new CreateSaleRequest(List.of(line(f.get(0), f.get(2), qty)), customerId,
                amountPaid == null ? null : bd(amountPaid), null, null, reason);
    }

    @Test
    @DisplayName("preview creditCheck reports limit, balance, after-this-sale and store credit")
    void previewCreditCheckNumbers() {
        Long customerId = customer(0, "2.00", "2500000.00");
        storeCredit(customerId, "200000.00");
        List<Long> f = fertilizer(3);

        SalePreviewResponse preview = saleService.preview(request(f, "100", customerId, null, null));

        assertThat(preview.canConfirm()).isTrue();
        assertThat(preview.totalAmount()).isEqualByComparingTo("2000000.00");
        CreditCheckResponse check = preview.creditCheck();
        assertThat(check).isNotNull();
        assertThat(check.customerId()).isEqualTo(customerId);
        assertThat(check.creditLimit()).isEqualByComparingTo("2500000.00");
        assertThat(check.currentBalance()).isEqualByComparingTo("0.00");
        assertThat(check.storeCredit()).isEqualByComparingTo("200000.00");
        assertThat(check.prepaidApplied()).isEqualByComparingTo("200000.00");
        assertThat(check.afterThisSale()).isEqualByComparingTo("1800000.00");
        assertThat(check.remainingCredit()).isEqualByComparingTo("700000.00");
        assertThat(check.exceeded()).isFalse();
        assertThat(check.overdueAmount()).isEqualByComparingTo("0.00");
        assertThat(check.daysOverdue()).isZero();
    }

    @Test
    @DisplayName("a walk-in preview returns creditCheck = null")
    void previewWithoutCustomer() {
        List<Long> f = fertilizer(3);

        SalePreviewResponse preview = saleService.preview(request(f, "100", null, null, null));

        assertThat(preview.creditCheck()).isNull();
    }

    @Test
    @DisplayName("preview warns when the limit is exceeded but never blocks and never 409s")
    void previewNeverBlocks() {
        Long customerId = customer(0, "2.00", "1000000.00");
        List<Long> f = fertilizer(3);

        SalePreviewResponse preview = saleService.preview(request(f, "100", customerId, "0", null));

        assertThat(preview.creditCheck().exceeded()).isTrue();
        assertThat(preview.creditCheck().remainingCredit()).isEqualByComparingTo("0.00");
        assertThat(preview.canConfirm()).isTrue();

        // Not enough stock is an issue on the entry, not an exception (INV-06 D10).
        SalePreviewResponse overSell = saleService.preview(request(f, "500", customerId, "0", null));
        assertThat(overSell.canConfirm()).isFalse();
        assertThat(overSell.creditCheck()).isNotNull();
    }

    @Test
    @DisplayName("confirming over the limit without a reason → 400 CREDIT_OVERRIDE_REASON_REQUIRED")
    void exceededWithoutReasonRejected() {
        Long customerId = customer(0, "2.00", "1000000.00");
        List<Long> f = fertilizer(3);

        assertThatThrownBy(() -> saleService.create(request(f, "100", customerId, "0", null)))
                .isInstanceOf(CreditOverrideReasonRequiredException.class)
                .satisfies(e -> assertThat(((CreditOverrideReasonRequiredException) e).getCode())
                        .isEqualTo("CREDIT_OVERRIDE_REASON_REQUIRED"));
        assertThat(debtRepository.findByCustomerIdOrderByIdAsc(customerId)).isEmpty();
    }

    @Test
    @DisplayName("confirming over the limit with a reason succeeds and stores the reason")
    void exceededWithReasonStored() {
        Long customerId = customer(0, "2.00", "1000000.00");
        List<Long> f = fertilizer(3);

        SaleTransactionResponse sale = saleService.create(
                request(f, "100", customerId, "0", "Khách quen, thu sau vụ lúa"));

        assertThat(sale.debtAmount()).isEqualByComparingTo("2000000.00");
        SaleTransaction stored = saleTransactionRepository.findById(sale.id()).orElseThrow();
        assertThat(stored.getCreditOverrideReason()).isEqualTo("Khách quen, thu sau vụ lúa");
    }

    @Test
    @DisplayName("a sale that stays inside the limit needs no reason")
    void insideLimitNeedsNoReason() {
        Long customerId = customer(0, "2.00", "5000000.00");
        List<Long> f = fertilizer(3);

        SaleTransactionResponse sale = saleService.create(request(f, "100", customerId, "0", null));

        assertThat(sale.debtAmount()).isEqualByComparingTo("2000000.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("2000000.00");
    }
}
