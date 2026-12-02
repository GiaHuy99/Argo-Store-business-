package com.agrostore.debt.it;

import com.agrostore.inventory.api.dto.CreateSaleRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step 5 — contracts §H row "Concurrency" (D12): the customer row is the single point of
 * serialisation for debt writes, and a sale always takes its product locks before the
 * customer lock, so a sale and a payment can never deadlock against each other.
 */
class DebtConcurrencyIT extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    @Test
    @DisplayName("two payments on one customer: no lost update, the balance is exact")
    void twoConcurrentPayments() throws Exception {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        List<Object> results = runConcurrently(
                () -> pay(customerId, "400000.00", false),
                () -> pay(customerId, "300000.00", false));

        assertThat(results).noneMatch(r -> r instanceof Throwable);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("300000.00");
        assertThat(debtRepository.findOpenFifo(customerId)).singleElement()
                .satisfies(d -> assertThat(d.getPrincipalRemaining()).isEqualByComparingTo("300000.00"));
        assertThat(ledgerRepository.findFirstByCustomerIdOrderByIdDesc(customerId).orElseThrow()
                .getBalanceAfter()).isEqualByComparingTo("300000.00");
    }

    @Test
    @DisplayName("a credit sale and a payment on the same customer in parallel do not deadlock (D12)")
    void saleAndPaymentInParallel() throws Exception {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        List<Long> f = fertilizer(3);
        CreateSaleRequest creditSale = new CreateSaleRequest(
                List.of(line(f.get(0), f.get(2), "50")), customerId, bd("0"), null, null, null);

        List<Object> results = runConcurrently(
                () -> saleService.create(creditSale),
                () -> pay(customerId, "400000.00", false));

        assertThat(results).noneMatch(r -> r instanceof Throwable);
        // 1 000 000 opening − 400 000 paid + 1 000 000 new credit sale (50 kg × 20 000)
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1600000.00");
        assertThat(debtRepository.findOpenFifo(customerId)).hasSize(2);
    }
}
