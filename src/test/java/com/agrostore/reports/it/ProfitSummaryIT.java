package com.agrostore.reports.it;

import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.it.DebtIntegrationTestBase;
import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice B1 of the profit module — TRD §6.6 invariants 1, 3, 6, 7 and 8, the §6.3 key set and the
 * two range errors.
 *
 * <p><b>Isolation.</b> The MySQL container is shared by the whole suite and the demo seeder runs,
 * so store-wide aggregates over "now" are polluted by other tests. Every case here therefore
 * works in its own long-past calendar month and <em>asserts the month is empty first</em>: if a
 * future test ever backdates into one of these months, that precondition fails loudly instead of
 * quietly changing an expected total. Fixtures are built through the real services and then
 * backdated with SQL, because no service accepts a past timestamp (and must not).
 */
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
class ProfitSummaryIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private JsonNode summary(LocalDate from, LocalDate to) throws Exception {
        String body = mvc.perform(get("/api/v1/reports/profit/summary")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static Set<String> fields(JsonNode node) {
        return StreamSupport.stream(((Iterable<String>) node::fieldNames).spliterator(), false)
                .collect(Collectors.toSet());
    }

    private static BigDecimal num(JsonNode node, String block, String field) {
        return node.get(block).get(field).decimalValue();
    }

    /** Asserts nothing else has ever been booked into this month, so exact totals are meaningful. */
    private void assumeEmptyMonth(LocalDate from, LocalDate to) throws Exception {
        JsonNode before = summary(from, to);
        assertThat(num(before, "accrued", "grossRevenue")).isEqualByComparingTo("0");
        assertThat(num(before, "accrued", "grossCogs")).isEqualByComparingTo("0");
        assertThat(num(before, "accrued", "interestCollected")).isEqualByComparingTo("0");
        assertThat(num(before, "losses", "shrinkageCost")).isEqualByComparingTo("0");
    }

    private void backdateSale(Long saleId, LocalDateTime at) {
        jdbc.update("UPDATE sale_transactions SET created_at = ? WHERE id = ?", Timestamp.valueOf(at), saleId);
    }

    /** 10 kg of fertilizer sold loose at 20 000/kg; no sealed-package bookkeeping involved. */
    private SaleTransactionResponse sellTenKilos() {
        List<Long> ids = fertilizer(5);
        return saleService.create(sale(line(ids.get(0), ids.get(2), "10")));
    }

    /**
     * The frozen cost of a sale, straight from the per-line snapshot and rounded as §6.4 requires.
     * {@code cost_price_base} is the line's <b>total</b> cost ({@code SaleServiceImpl} stores
     * {@code baseQtyDeducted × avgCostPriceBase}), so it is summed as it stands — multiplying by
     * the quantity again would count it twice.
     */
    private BigDecimal frozenCogs(Long saleId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(ROUND(cost_price_base, 2)), 0)
                FROM sale_line_items WHERE sale_id = ?
                """, BigDecimal.class, saleId);
    }

    @Test
    @DisplayName("§6.6/1 — a closed period is reproducible: a later receipt at a new price cannot move its COGS")
    void closedPeriodIsReproducible() throws Exception {
        LocalDate from = LocalDate.of(2019, 3, 1);
        LocalDate to = LocalDate.of(2019, 3, 31);
        assumeEmptyMonth(from, to);

        SaleTransactionResponse saleResponse = sellTenKilos();
        backdateSale(saleResponse.id(), LocalDateTime.of(2019, 3, 31, 23, 50));
        Long productId = saleResponse.lineItems().get(0).productId();

        BigDecimal expectedCogs = frozenCogs(saleResponse.id());
        JsonNode first = summary(from, to);
        assertThat(num(first, "accrued", "grossRevenue")).isEqualByComparingTo("200000.00");
        assertThat(num(first, "accrued", "grossCogs")).isEqualByComparingTo(expectedCogs);

        // A sale at 23:50 on the last day belongs to that day: the window is [from, to+1day).
        assertThat(num(summary(from, to.minusDays(1)), "accrued", "grossRevenue")).isEqualByComparingTo("0");

        BigDecimal avgCostBefore = avgCost(productId);
        receive(productId, unitOf(productId, "Bao 50kg"), "5", "1500000");
        assertThat(avgCost(productId)).isGreaterThan(avgCostBefore); // the moving average really did move

        JsonNode second = summary(from, to);
        assertThat(num(second, "accrued", "grossCogs")).isEqualByComparingTo(expectedCogs);
        assertThat(num(second, "accrued", "salesProfit")).isEqualByComparingTo(num(first, "accrued", "salesProfit"));
    }

    private BigDecimal avgCost(Long productId) {
        return jdbc.queryForObject("SELECT avg_cost_price_base FROM products WHERE id = ?", BigDecimal.class, productId);
    }

    private Long unitOf(Long productId, String name) {
        return jdbc.queryForObject("SELECT id FROM product_packaging_units WHERE product_id = ? AND unit_name = ?",
                Long.class, productId, name);
    }

    @Test
    @DisplayName("§6.6/3 — a return reverses revenue and the original frozen cost, by returned_at")
    void returnReversesRevenueAndFrozenCost() throws Exception {
        LocalDate from = LocalDate.of(2019, 4, 1);
        LocalDate to = LocalDate.of(2019, 4, 30);
        assumeEmptyMonth(from, to);

        SaleTransactionResponse saleResponse = sellTenKilos();
        backdateSale(saleResponse.id(), LocalDateTime.of(2019, 4, 2, 9, 0));
        BigDecimal grossCogs = frozenCogs(saleResponse.id());

        SaleReturnResponse returnResponse = returnService.create(new CreateReturnRequest(
                saleResponse.id(), saleResponse.lineItems().get(0).id(), bd("4"), "IT return"));
        jdbc.update("UPDATE sale_returns SET returned_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.of(2019, 4, 20, 10, 0)), returnResponse.id());

        BigDecimal expectedReversed = jdbc.queryForObject("""
                SELECT ROUND(li.cost_price_base * r.base_qty_restored
                             / NULLIF(li.base_qty_deducted, 0), 2)
                FROM sale_returns r JOIN sale_line_items li ON li.id = r.line_item_id
                WHERE r.id = ?
                """, BigDecimal.class, returnResponse.id());

        JsonNode node = summary(from, to);
        assertThat(num(node, "accrued", "refunds")).isEqualByComparingTo(returnResponse.refundAmount());
        assertThat(num(node, "accrued", "cogsReversed")).isEqualByComparingTo(expectedReversed);
        assertThat(num(node, "accrued", "netRevenue"))
                .isEqualByComparingTo(bd("200000.00").subtract(returnResponse.refundAmount()));
        assertThat(num(node, "accrued", "netCogs")).isEqualByComparingTo(grossCogs.subtract(expectedReversed));
        assertThat(num(node, "accrued", "salesProfit"))
                .isEqualByComparingTo(num(node, "accrued", "netRevenue").subtract(num(node, "accrued", "netCogs")));
        // The refund is both a revenue reversal and a visible loss line (§6.3).
        assertThat(num(node, "losses", "refundAmount")).isEqualByComparingTo(returnResponse.refundAmount());
    }

    @Test
    @DisplayName("§6.6/6 — interest collected never leaks into revenue or COGS")
    void interestIsNeverPartOfTheGoodsFigures() throws Exception {
        LocalDate from = LocalDate.of(2019, 5, 1);
        LocalDate to = LocalDate.of(2019, 5, 31);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "2.00", "5000000.00");
        Long debtId = openingBalance(customerId, "1000000.00", today().minusDays(60), today().minusDays(60));
        accrue(customerId, debtId, "20000.00", today().minusDays(1));
        DebtPaymentResponse payment = pay(customerId, "20000.00", false);
        jdbc.update("UPDATE debt_payments SET paid_on = ? WHERE id = ?",
                LocalDate.of(2019, 5, 15), payment.id());

        JsonNode node = summary(from, to);
        assertThat(num(node, "accrued", "interestCollected")).isEqualByComparingTo("20000.00");
        assertThat(num(node, "interest", "collected")).isEqualByComparingTo("20000.00");
        // No goods moved in this month, so every goods figure must still be zero.
        assertThat(num(node, "accrued", "grossRevenue")).isEqualByComparingTo("0");
        assertThat(num(node, "accrued", "netRevenue")).isEqualByComparingTo("0");
        assertThat(num(node, "accrued", "grossCogs")).isEqualByComparingTo("0");
        assertThat(num(node, "accrued", "netCogs")).isEqualByComparingTo("0");
        assertThat(num(node, "accrued", "salesProfit")).isEqualByComparingTo("0");
        assertThat(num(node, "accrued", "netProfit")).isEqualByComparingTo("20000.00");
        // marginPercent divides by revenue, so it stays null rather than exploding (brief).
        assertThat(node.get("accrued").get("marginPercent").isNull()).isTrue();
    }

    @Test
    @DisplayName("§6.6/7 — shrinkage is a loss line, never part of COGS, and netProfit excludes it")
    void shrinkageIsALossNotACostOfGoods() throws Exception {
        LocalDate from = LocalDate.of(2019, 6, 1);
        LocalDate to = LocalDate.of(2019, 6, 30);
        assumeEmptyMonth(from, to);

        List<Long> ids = fertilizer(10);
        BigDecimal shrinkage = jdbc.queryForObject("""
                SELECT shrinkage_cost FROM stock_receipts
                WHERE product_id = ? ORDER BY id DESC LIMIT 1
                """, BigDecimal.class, ids.get(0));
        assertThat(shrinkage).isGreaterThan(BigDecimal.ZERO); // V12 books 2 % on every receipt
        jdbc.update("UPDATE stock_receipts SET received_at = ? WHERE product_id = ?",
                Timestamp.valueOf(LocalDateTime.of(2019, 6, 10, 8, 0)), ids.get(0));

        JsonNode node = summary(from, to);
        assertThat(num(node, "losses", "shrinkageCost")).isEqualByComparingTo(shrinkage);
        assertThat(num(node, "accrued", "grossCogs")).isEqualByComparingTo("0");
        assertThat(num(node, "accrued", "netCogs")).isEqualByComparingTo("0");
        assertThat(num(node, "accrued", "netProfit")).isEqualByComparingTo("0"); // D-F6: losses stay out
        assertThat(node.get("netProfitAfterLosses").decimalValue())
                .isEqualByComparingTo(shrinkage.negate().setScale(2));
    }

    @Test
    @DisplayName("§6.3 — the response key set is the contract, every block included")
    void responseShapeMatchesTheContract() throws Exception {
        JsonNode node = summary(LocalDate.of(2019, 1, 1), LocalDate.of(2019, 1, 31));

        assertThat(fields(node)).containsExactlyInAnyOrder(
                "from", "to", "accrued", "realized", "interest", "losses", "netProfitAfterLosses",
                // FIN-10 appended these two; the existing seven keep their meaning and values.
                "operating", "netProfitForMonth");
        assertThat(node.get("from").asText()).isEqualTo("2019-01-01");
        assertThat(node.get("to").asText()).isEqualTo("2019-01-31");
        // Slice B2 filled this block; the key set is part of the contract (§6.3).
        assertThat(fields(node.get("realized"))).containsExactlyInAnyOrder(
                "realizedRevenue", "realizedCogs", "realizedSalesProfit",
                "recoveredOpeningBalance", "interestCollected", "netProfit", "marginPercent");
        assertThat(fields(node.get("accrued"))).containsExactlyInAnyOrder(
                "grossRevenue", "refunds", "netRevenue", "grossCogs", "cogsReversed", "netCogs",
                "salesProfit", "interestCollected", "netProfit", "marginPercent");
        assertThat(fields(node.get("interest"))).containsExactlyInAnyOrder(
                "accrued", "collected", "writtenOff", "waived",
                "graceDaysGranted", "graceValueEstimate", "isEstimate", "receivable");
        assertThat(fields(node.get("losses"))).containsExactlyInAnyOrder(
                "shrinkageCost", "principalWrittenOff", "refundAmount");
        assertThat(node.get("interest").get("isEstimate").asBoolean()).isTrue();
        // Zero revenue ⇒ no margin at all, never 0 % (brief).
        assertThat(node.get("accrued").get("marginPercent").isNull()).isTrue();
    }

    @Test
    @DisplayName("§6.6/8 — USER is refused, MANAGER and ADMIN are served (FIN-09 as relaxed)")
    void onlyAdminAndManagerMaySeeProfit() throws Exception {
        mvc.perform(get("/api/v1/reports/profit/summary").with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reports/profit/summary").with(user("mgr").roles("MANAGER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/reports/profit/summary").with(user("owner").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Range validation — to < from is INVALID_REPORT_RANGE, over 366 days is REPORT_QUERY_TOO_BROAD")
    void rangeIsValidated() throws Exception {
        mvc.perform(get("/api/v1/reports/profit/summary")
                        .param("from", "2026-03-10").param("to", "2026-03-09"))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.code").value("INVALID_REPORT_RANGE"));

        mvc.perform(get("/api/v1/reports/profit/summary")
                        .param("from", "2024-01-01").param("to", "2025-12-31"))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.code").value("REPORT_QUERY_TOO_BROAD"));

        // Exactly the cap is allowed (366 days, 2024 being a leap year).
        mvc.perform(get("/api/v1/reports/profit/summary")
                        .param("from", "2024-01-01").param("to", "2024-12-31"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("D-F4 — both parameters absent reports the current calendar month from the injected Clock")
    void defaultPeriodIsTheCurrentMonth() throws Exception {
        String body = mvc.perform(get("/api/v1/reports/profit/summary"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);

        LocalDate firstOfMonth = today().withDayOfMonth(1);
        assertThat(node.get("from").asText()).isEqualTo(firstOfMonth.toString());
        assertThat(node.get("to").asText()).isEqualTo(firstOfMonth.plusMonths(1).minusDays(1).toString());
    }
}
