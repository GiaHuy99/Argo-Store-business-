package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.CreatePaymentRequest;
import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.inventory.exception.IdempotencyKeyMissingException;
import com.agrostore.inventory.exception.IdempotencyKeyReusedException;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.IdempotentResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Step 5 — D14 (contracts §H row "Idempotency"): payments, reversals and opening balances
 * all go through the existing {@code idempotency_records} table with their own endpoint value.
 */
class DebtIdempotencyIT extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    private CreatePaymentRequest request(Long customerId, String amount) {
        return new CreatePaymentRequest(customerId, bd(amount), null, null, "IT", false);
    }

    @Test
    @DisplayName("replaying a payment with the same key and body returns the same receipt once")
    void paymentReplay() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        String idempotencyKey = key();
        CreatePaymentRequest body = request(customerId, "400000.00");

        IdempotentResult<DebtPaymentResponse> first = paymentService.record(body, idempotencyKey);
        IdempotentResult<DebtPaymentResponse> replay = paymentService.record(body, idempotencyKey);

        assertThat(first.replayed()).isFalse();
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body().id()).isEqualTo(first.body().id());
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("600000.00");
        assertThat(ledgerRepository.countByCustomerId(customerId)).isEqualTo(2);
    }

    @Test
    @DisplayName("the same key with a different body → 422 IDEMPOTENCY_KEY_REUSED")
    void differentBodySameKey() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        String idempotencyKey = key();
        paymentService.record(request(customerId, "400000.00"), idempotencyKey);

        assertThatThrownBy(() -> paymentService.record(request(customerId, "500000.00"), idempotencyKey))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("600000.00");
    }

    @Test
    @DisplayName("a missing Idempotency-Key header is rejected before any work (400)")
    void missingHeader() {
        assertThatThrownBy(() -> IdempotencyService.requireKey(null))
                .isInstanceOf(IdempotencyKeyMissingException.class);
        assertThatThrownBy(() -> IdempotencyService.requireKey("  "))
                .isInstanceOf(IdempotencyKeyMissingException.class);
    }

    @Test
    @DisplayName("two parallel duplicates with one key create one payment and move the balance once")
    void parallelDuplicates() throws Exception {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        String idempotencyKey = key();
        CreatePaymentRequest body = request(customerId, "400000.00");

        List<Object> results = runConcurrently(
                () -> paymentService.record(body, idempotencyKey),
                () -> paymentService.record(body, idempotencyKey));

        long succeeded = results.stream().filter(r -> r instanceof IdempotentResult).count();
        assertThat(succeeded).isGreaterThanOrEqualTo(1);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("600000.00");
        assertThat(paymentRepository.search(customerId, null, null,
                org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("replaying a reversal returns the same reversal receipt")
    void reversalReplay() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        DebtPaymentResponse payment = pay(customerId, "400000.00", false);
        String idempotencyKey = key();
        ReversePaymentRequest body = new ReversePaymentRequest("thu nhầm");

        IdempotentResult<DebtPaymentResponse> first =
                paymentService.reverse(payment.id(), body, idempotencyKey);
        IdempotentResult<DebtPaymentResponse> replay =
                paymentService.reverse(payment.id(), body, idempotencyKey);

        assertThat(first.replayed()).isFalse();
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body().id()).isEqualTo(first.body().id());
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
    }

    @Test
    @DisplayName("replaying an opening balance returns the same debt and creates no second row")
    void openingBalanceReplay() {
        Long customerId = customer(0, "2.00");
        String idempotencyKey = key();
        OpeningBalanceRequest body = new OpeningBalanceRequest(bd("1500000.00"), OPENED, DUE, "sổ cũ");

        IdempotentResult<CustomerDebtResponse> first =
                openingBalanceService.create(customerId, body, idempotencyKey);
        IdempotentResult<CustomerDebtResponse> replay =
                openingBalanceService.create(customerId, body, idempotencyKey);

        assertThat(first.replayed()).isFalse();
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body().id()).isEqualTo(first.body().id());
        assertThat(debtRepository.findByCustomerIdOrderByIdAsc(customerId)).hasSize(1);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1500000.00");
    }
}
