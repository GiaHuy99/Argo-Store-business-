package com.agrostore.debt.it;

import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HIGH-4 (backend review): DEBT-08 added three debt fields to {@code SaleReturnResponse}, and
 * {@code ReturnServiceImpl.search} filled them by calling {@code describe(...)} for every row
 * — two queries each plus a lazy {@code originalSale} load, so a 200-row page issued 400-600
 * queries where it used to issue one. The handoff listed it as pre-existing; it was not, the
 * bulk endpoint simply started calling the per-row helper.
 *
 * <p>This test asserts the fix the way it has to be asserted: by counting the statements
 * Hibernate actually prepares for one page, so the N+1 cannot come back unnoticed. The payload
 * is asserted too — a batch that returns the wrong numbers is not a fix.
 */
class ReturnSearchQueryCountIT extends DebtIntegrationTestBase {

    /** Enough rows that a per-row lookup is unmistakable, few enough to stay fast. */
    private static final int RETURNS = 6;

    /** The whole page must cost a small constant number of statements, not O(rows). */
    private static final int STATEMENT_BUDGET = 12;

    @Autowired EntityManagerFactory entityManagerFactory;

    private Statistics statistics() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        return statistics;
    }

    @Test
    @DisplayName("HIGH-4: one page of returns costs a constant number of queries, not two per row")
    void searchDoesNotQueryPerRow() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(RETURNS * 2);

        // One credit sale per return, each left fully unpaid so each carries its own debt —
        // the worst case for the old per-row lookup.
        List<Long> saleIds = new java.util.ArrayList<>();
        for (int i = 0; i < RETURNS; i++) {
            SaleTransactionResponse sale = saleService.create(new CreateSaleRequest(
                    List.of(line(f.get(0), f.get(2), "100")), customerId, bd("0"), null,
                    LocalDate.now().minusDays(40), null));
            saleIds.add(sale.id());
            returnService.create(new CreateReturnRequest(sale.id(),
                    sale.lineItems().getFirst().id(), bd("25"), 0, "IT return " + i));
        }

        Statistics statistics = statistics();
        statistics.clear();

        // A page wide enough to hold this test's rows alongside the other suites' returns in
        // the shared container; the batched lookup costs the same either way, which is the point.
        Page<SaleReturnResponse> page = returnService.search(null, PageRequest.of(0, 200));

        long statements = statistics.getPrepareStatementCount();
        assertThat(page.getContent()).hasSizeGreaterThanOrEqualTo(RETURNS);
        assertThat(statements)
                .as("one page of %d returns must not cost two queries per row", RETURNS)
                .isLessThanOrEqualTo(STATEMENT_BUDGET);

        // And the DEBT-08 fields are still right: 25 kg of 100 at 20 000 đ/kg = 500 000 off
        // the principal of that sale's debt, nothing in cash, interest untouched (D18).
        List<SaleReturnResponse> mine = page.getContent().stream()
                .filter(r -> saleIds.contains(r.originalSaleId()))
                .toList();
        assertThat(mine).hasSize(RETURNS);
        assertThat(mine).allSatisfy(r -> {
            assertThat(r.refundAmount()).isEqualByComparingTo("500000.00");
            assertThat(r.debtReduced()).isEqualByComparingTo("500000.00");
            assertThat(r.cashRefund()).isEqualByComparingTo("0.00");
            assertThat(r.interestStillOwed()).isEqualByComparingTo("0.00");
        });
    }

    @Test
    @DisplayName("the batched page says exactly what findById says for the same return")
    void searchAgreesWithFindById() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(3);
        SaleTransactionResponse sale = saleService.create(new CreateSaleRequest(
                List.of(line(f.get(0), f.get(2), "100")), customerId, bd("0"), null,
                LocalDate.now().minusDays(40), null));
        SaleReturnResponse created = returnService.create(new CreateReturnRequest(sale.id(),
                sale.lineItems().getFirst().id(), bd("40"), 0, "IT return"));

        SaleReturnResponse byId = returnService.findById(created.id());
        SaleReturnResponse fromPage = returnService
                .search(sale.id(), PageRequest.of(0, 20)).getContent().getFirst();

        assertThat(fromPage).isEqualTo(byId);
    }
}
