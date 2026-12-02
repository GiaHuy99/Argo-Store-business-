package com.agrostore.reports.it;

import com.agrostore.debt.it.DebtIntegrationTestBase;
import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.ProductRequest;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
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
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice B3 — the FIN-08 dimensions and FIN-07 crop season: §6.6 invariant 2, the by-season range
 * derivation (including the wrap into {@code year + 1}), a negative-margin product that is never
 * hidden, and the §6.6/8 role matrix on all four new endpoints.
 *
 * <p><b>Isolation.</b> Same arrangement as {@code ProfitSummaryIT} and {@code RealizedProfitIT}:
 * the MySQL container, the Spring context and the demo seeder are shared, so every case works in
 * its own long-past month and asserts the month is empty first. B1 owns 2019-01 and 2019-03…06,
 * B2 owns 2019-07…10 and 2020-02…05; this class owns <b>2019-11, 2019-12, 2020-01</b>, <b>2020-11/12</b>
 * (the invariant-2 case whose sale falls outside the period) and the crop year <b>2021</b>.
 */
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
class ProfitDimensionsIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private JsonNode getJson(String url, String... params) throws Exception {
        var request = get(url);
        for (int i = 0; i < params.length; i += 2) {
            request = request.param(params[i], params[i + 1]);
        }
        String body = mvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private JsonNode summary(LocalDate from, LocalDate to) throws Exception {
        return getJson("/api/v1/reports/profit/summary", "from", from.toString(), "to", to.toString());
    }

    private JsonNode byProduct(LocalDate from, LocalDate to, String categoryId) throws Exception {
        return getJson("/api/v1/reports/profit/by-product",
                "from", from.toString(), "to", to.toString(),
                "categoryId", categoryId, "size", "200");
    }

    private static List<JsonNode> rows(JsonNode page) {
        return StreamSupport.stream(page.get("content").spliterator(), false).toList();
    }

    private static BigDecimal sum(List<JsonNode> rows, String field) {
        return rows.stream().map(r -> r.get(field).decimalValue())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal num(JsonNode node, String block, String field) {
        return node.get(block).get(field).decimalValue();
    }

    /** Nothing has ever been booked into this month, so the exact totals below are meaningful. */
    private void assumeEmptyMonth(LocalDate from, LocalDate to) throws Exception {
        JsonNode before = summary(from, to);
        assertThat(num(before, "accrued", "grossRevenue")).isEqualByComparingTo("0");
        assertThat(num(before, "accrued", "refunds")).isEqualByComparingTo("0");
        assertThat(num(before, "accrued", "salesProfit")).isEqualByComparingTo("0");
        assertThat(rows(byProduct(from, to, ""))).isEmpty();
    }

    /**
     * A product that can only be sold at a loss: cost 1 000 000 per 50 kg bag (20 000/kg) against
     * a shelf price of 10 000/kg. Its own category, so the {@code categoryId} filter can be
     * exercised without touching the shared {@code "Test"} category of the other fixtures.
     * Returns {@code [product, bao50, kg, category]}.
     */
    private Object[] lossMaker() {
        String category = "LOSS-" + UUID.randomUUID().toString().substring(0, 8);
        Long product = productService.create(new ProductRequest(
                "IT loss " + UUID.randomUUID().toString().substring(0, 8),
                category, "TEST", BaseUnit.GRAM, SaleMode.PARTIAL, null)).id();
        Long bao = packageUnit(product, "Bao 50kg", "50000", "500000", "600000");
        Long kg = measureUnit(product, "Kg", "1000", "10000", "0.1");
        receive(product, bao, "1", "1000000");
        return new Object[]{product, bao, kg, category};
    }

    private void backdateSale(Long saleId, LocalDateTime at) {
        jdbc.update("UPDATE sale_transactions SET created_at = ? WHERE id = ?", Timestamp.valueOf(at), saleId);
    }

    private void addCrop(Long customerId, String cropType, int plantingMonth, int harvestMonth) {
        jdbc.update("""
                INSERT INTO customer_crops (customer_id, crop_type, area_value, area_unit,
                                            planting_month, expected_harvest_month, notes, created_at)
                VALUES (?, ?, 1.0000, 'CONG', ?, ?, NULL, CURRENT_TIMESTAMP)
                """, customerId, cropType, plantingMonth, harvestMonth);
    }

    @Test
    @DisplayName("§6.6/2 — Σ ProductProfitRow.margin equals accrued.salesProfit of the same period, to the cent")
    void productMarginsSumToTheAccruedSalesProfit() throws Exception {
        LocalDate from = LocalDate.of(2019, 11, 1);
        LocalDate to = LocalDate.of(2019, 11, 30);
        assumeEmptyMonth(from, to);

        // A profitable product, a loss-making one, and a return — the three shapes that could
        // each introduce a rounding drift between the dimension rows and the store-wide summary.
        List<Long> fertilizer = fertilizer(5);
        SaleTransactionResponse profitable = saleService.create(
                sale(line(fertilizer.get(0), fertilizer.get(2), "10")));
        backdateSale(profitable.id(), LocalDateTime.of(2019, 11, 5, 9, 0));

        Object[] loss = lossMaker();
        SaleTransactionResponse atALoss = saleService.create(
                sale(line((Long) loss[0], (Long) loss[2], "2")));
        backdateSale(atALoss.id(), LocalDateTime.of(2019, 11, 6, 9, 0));

        SaleReturnResponse returned = returnService.create(new CreateReturnRequest(
                profitable.id(), profitable.lineItems().get(0).id(), bd("4"), "IT dimension return"));
        jdbc.update("UPDATE sale_returns SET returned_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.of(2019, 11, 20, 10, 0)), returned.id());

        JsonNode period = summary(from, to);
        List<JsonNode> productRows = rows(byProduct(from, to, ""));
        assertThat(productRows).hasSize(2);

        // The invariant itself: the dimension cannot disagree with the total it is a cut of.
        assertThat(sum(productRows, "margin"))
                .isEqualByComparingTo(num(period, "accrued", "salesProfit"));
        assertThat(sum(productRows, "revenue"))
                .isEqualByComparingTo(num(period, "accrued", "netRevenue"));
        assertThat(sum(productRows, "cogs"))
                .isEqualByComparingTo(num(period, "accrued", "netCogs"));
        assertThat(sum(productRows, "refundAmount"))
                .isEqualByComparingTo(num(period, "accrued", "refunds"));

        // And the same cut one level up: by-category must reconcile with by-product.
        JsonNode categories = getJson("/api/v1/reports/profit/by-category",
                "from", from.toString(), "to", to.toString());
        List<JsonNode> categoryRows = StreamSupport.stream(categories.spliterator(), false).toList();
        assertThat(sum(categoryRows, "margin"))
                .isEqualByComparingTo(num(period, "accrued", "salesProfit"));

        // No interest field on a product row — interest cannot be attributed to one (FIN-08).
        assertThat(productRows.get(0).fieldNames()).toIterable().doesNotContain(
                "interestPaid", "interestCollected", "realizedRevenue");
    }

    @Test
    @DisplayName("FIN-08 — a product sold at a loss is reported with a negative margin, never hidden or filtered")
    void negativeMarginProductIsReported() throws Exception {
        LocalDate from = LocalDate.of(2019, 12, 1);
        LocalDate to = LocalDate.of(2019, 12, 31);
        assumeEmptyMonth(from, to);

        List<Long> fertilizer = fertilizer(5);
        SaleTransactionResponse profitable = saleService.create(
                sale(line(fertilizer.get(0), fertilizer.get(2), "10")));
        backdateSale(profitable.id(), LocalDateTime.of(2019, 12, 4, 9, 0));

        Object[] loss = lossMaker();
        SaleTransactionResponse atALoss = saleService.create(
                sale(line((Long) loss[0], (Long) loss[2], "2")));
        backdateSale(atALoss.id(), LocalDateTime.of(2019, 12, 5, 9, 0));

        List<JsonNode> all = rows(byProduct(from, to, ""));
        System.out.println("DEBUG fertilizer=" + fertilizer + " lossProduct=" + loss[0]
                + " lossKgUnit=" + loss[2] + " rows=" + all
                + " lines=" + jdbc.queryForList(
                "SELECT sl.product_id, sl.base_qty_deducted, sl.cost_price_base, sl.subtotal"
                        + " FROM sale_line_items sl WHERE sl.sale_id IN (?, ?)",
                profitable.id(), atALoss.id()));
        assertThat(all).hasSize(2);
        // Default sort is margin,desc, so the loss lands last — present, not suppressed.
        assertThat(all.get(0).get("margin").decimalValue()).isPositive();
        JsonNode lossRow = all.get(all.size() - 1);
        assertThat(lossRow.get("productId").asLong()).isEqualTo((Long) loss[0]);
        assertThat(lossRow.get("revenue").decimalValue()).isEqualByComparingTo("20000.00");
        assertThat(lossRow.get("cogs").decimalValue()).isEqualByComparingTo("40000.00");
        assertThat(lossRow.get("margin").decimalValue()).isEqualByComparingTo("-20000.00");
        assertThat(lossRow.get("marginPercent").decimalValue()).isEqualByComparingTo("-100.00");
        assertThat(lossRow.get("baseQtySold").decimalValue()).isEqualByComparingTo("2000.0000");
        assertThat(lossRow.get("category").asText()).isEqualTo(loss[3]);

        // categoryId narrows to that one category and keeps the negative row.
        List<JsonNode> filtered = rows(byProduct(from, to, (String) loss[3]));
        assertThat(filtered).hasSize(1);
        assertThat(filtered.get(0).get("margin").decimalValue()).isEqualByComparingTo("-20000.00");
    }

    @Test
    @DisplayName("by-season — the period is derived from customer_crops and the year; harvest before planting crosses into year+1")
    void seasonRangeIsDerivedFromTheCropsAndTheYear() throws Exception {
        Long customerId = customer(0, "0.00", "5000000.00");
        addCrop(customerId, "COFFEE", 11, 2);

        // One crop, harvest month 2 < planting month 11 ⇒ the season ends in the next year.
        JsonNode oneCrop = getJson("/api/v1/reports/profit/by-season",
                "customerId", String.valueOf(customerId), "year", "2021");
        assertThat(oneCrop.get("year").asInt()).isEqualTo(2021);
        assertThat(oneCrop.get("from").asText()).isEqualTo("2021-11-01");
        assertThat(oneCrop.get("to").asText()).isEqualTo("2022-02-28");
        assertThat(oneCrop.get("crossesYearBoundary").asBoolean()).isTrue();
        assertThat(oneCrop.get("cropCount").asInt()).isEqualTo(1);
        assertThat(oneCrop.get("spansMultipleCrops").asBoolean()).isFalse();
        assertThat(oneCrop.get("figures").get("customerId").asLong()).isEqualTo(customerId);
        assertThat(oneCrop.get("figures").get("revenue").decimalValue()).isEqualByComparingTo("0");

        // A second, earlier crop that does not wrap: the reported span is the widest of the two.
        addCrop(customerId, "RICE", 10, 12);
        JsonNode twoCrops = getJson("/api/v1/reports/profit/by-season",
                "customerId", String.valueOf(customerId), "year", "2021");
        assertThat(twoCrops.get("from").asText()).isEqualTo("2021-10-01");
        assertThat(twoCrops.get("to").asText()).isEqualTo("2022-02-28");
        assertThat(twoCrops.get("cropCount").asInt()).isEqualTo(2);
        assertThat(twoCrops.get("spansMultipleCrops").asBoolean()).isTrue();
        assertThat(twoCrops.get("crossesYearBoundary").asBoolean()).isTrue();

        List<JsonNode> crops = StreamSupport.stream(twoCrops.get("crops").spliterator(), false).toList();
        assertThat(crops).hasSize(2);
        JsonNode rice = crops.stream().filter(c -> "RICE".equals(c.get("cropType").asText())).findFirst().orElseThrow();
        assertThat(rice.get("from").asText()).isEqualTo("2021-10-01");
        assertThat(rice.get("to").asText()).isEqualTo("2021-12-31");
        assertThat(rice.get("crossesYearBoundary").asBoolean()).isFalse();
        JsonNode coffee = crops.stream().filter(c -> "COFFEE".equals(c.get("cropType").asText())).findFirst().orElseThrow();
        assertThat(coffee.get("to").asText()).isEqualTo("2022-02-28");
        assertThat(coffee.get("crossesYearBoundary").asBoolean()).isTrue();

        // Year omitted ⇒ the current year from the injected Clock, never from the database.
        JsonNode currentYear = getJson("/api/v1/reports/profit/by-season",
                "customerId", String.valueOf(customerId));
        int thisYear = today().getYear();
        assertThat(currentYear.get("year").asInt()).isEqualTo(thisYear);
        assertThat(currentYear.get("from").asText()).isEqualTo(thisYear + "-10-01");

        // A customer with no crop row has no season to report: 400, not an invented calendar year.
        Long cropless = customer(0, "0.00", "5000000.00");
        mvc.perform(get("/api/v1/reports/profit/by-season")
                        .param("customerId", String.valueOf(cropless)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("§6.6/8 — USER is refused on all four dimension endpoints, MANAGER and ADMIN are served")
    void onlyAdminAndManagerMaySeeTheDimensions() throws Exception {
        Long customerId = customer(0, "0.00", "5000000.00");
        addCrop(customerId, "COFFEE", 4, 9);

        List<String> urls = List.of(
                "/api/v1/reports/profit/by-product",
                "/api/v1/reports/profit/by-category",
                "/api/v1/reports/profit/by-customer",
                "/api/v1/reports/profit/by-season");

        for (String url : urls) {
            mvc.perform(get(url).param("customerId", String.valueOf(customerId))
                            .with(user("clerk").roles("USER")))
                    .andExpect(status().isForbidden());
            mvc.perform(get(url).param("customerId", String.valueOf(customerId))
                            .with(user("mgr").roles("MANAGER")))
                    .andExpect(status().isOk());
            mvc.perform(get(url).param("customerId", String.valueOf(customerId))
                            .with(user("owner").roles("ADMIN")))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("by-customer — goods margin plus the interest actually paid, beside the current debt")
    void customerRowCarriesGoodsMarginInterestAndDebt() throws Exception {
        // 2020-01 is this test's own month — the invariant-2 case above owns 2019-11 and asserts
        // it holds exactly two products, so no other case may book a sale there.
        LocalDate from = LocalDate.of(2020, 1, 1);
        LocalDate to = LocalDate.of(2020, 1, 31);

        Long customerId = customer(0, "0.00", "5000000.00");
        List<Long> fertilizer = fertilizer(5);
        SaleTransactionResponse credit = saleService.create(new com.agrostore.inventory.api.dto.CreateSaleRequest(
                List.of(line(fertilizer.get(0), fertilizer.get(2), "10")),
                customerId, BigDecimal.ZERO, null, null, null));
        backdateSale(credit.id(), LocalDateTime.of(2020, 1, 12, 9, 0));

        JsonNode page = getJson("/api/v1/reports/profit/by-customer",
                "from", from.toString(), "to", to.toString(), "size", "200");
        JsonNode row = rows(page).stream()
                .filter(r -> r.get("customerId").asLong() == customerId)
                .findFirst().orElseThrow();

        assertThat(row.get("fullName").asText()).isNotBlank();
        assertThat(row.get("revenue").decimalValue()).isEqualByComparingTo("200000.00");
        assertThat(row.get("goodsMargin").decimalValue()).isEqualByComparingTo(
                row.get("revenue").decimalValue().subtract(row.get("cogs").decimalValue()));
        assertThat(row.get("interestPaid").decimalValue()).isEqualByComparingTo("0");
        assertThat(row.get("totalContribution").decimalValue()).isEqualByComparingTo(
                row.get("goodsMargin").decimalValue().add(row.get("interestPaid").decimalValue()));
        // Outstanding figures are the current balances the debt ledger maintains, not period ones.
        assertThat(row.get("outstandingPrincipal").decimalValue()).isEqualByComparingTo("200000.00");
        assertThat(row.get("outstandingInterest").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("§6.6/2 — a period whose only return belongs to a sale OUTSIDE it: the negative product row still sums to accrued.salesProfit")
    void returnOfASaleOutsideThePeriodStillReconciles() throws Exception {
        LocalDate from = LocalDate.of(2020, 12, 1);
        LocalDate to = LocalDate.of(2020, 12, 31);
        assumeEmptyMonth(from, to);

        // Sold in November, returned in December. The two date windows of the dimension query —
        // sales by created_at, returns by returned_at — are on different sides of the boundary
        // here, the one shape where they could drift apart.
        List<Long> fertilizer = fertilizer(5);
        SaleTransactionResponse soldEarlier = saleService.create(
                sale(line(fertilizer.get(0), fertilizer.get(2), "10")));
        backdateSale(soldEarlier.id(), LocalDateTime.of(2020, 11, 18, 9, 0));
        SaleReturnResponse returned = returnService.create(new CreateReturnRequest(
                soldEarlier.id(), soldEarlier.lineItems().get(0).id(), bd("4"), "IT out-of-period sale"));
        jdbc.update("UPDATE sale_returns SET returned_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.of(2020, 12, 9, 10, 0)), returned.id());

        // Plus one product genuinely sold inside the period, so the fixture is not all negatives.
        Object[] loss = lossMaker();
        SaleTransactionResponse soldInside = saleService.create(
                sale(line((Long) loss[0], (Long) loss[2], "2")));
        backdateSale(soldInside.id(), LocalDateTime.of(2020, 12, 10, 9, 0));

        JsonNode period = summary(from, to);
        List<JsonNode> productRows = rows(byProduct(from, to, ""));
        assertThat(productRows).hasSize(2);

        // The returned product's row: revenue and COGS are both negative, the return having no
        // sale of its own inside the period to offset.
        JsonNode negative = productRows.stream()
                .filter(r -> r.get("revenue").decimalValue().signum() < 0)
                .findFirst().orElseThrow();
        assertThat(negative.get("revenue").decimalValue())
                .isEqualByComparingTo(returned.refundAmount().negate());
        assertThat(negative.get("cogs").decimalValue()).isNegative();
        assertThat(negative.get("margin").decimalValue()).isEqualByComparingTo(
                negative.get("revenue").decimalValue().subtract(negative.get("cogs").decimalValue()));

        // Invariant 2 unchanged by the negative row.
        assertThat(sum(productRows, "margin"))
                .isEqualByComparingTo(num(period, "accrued", "salesProfit"));
        assertThat(sum(productRows, "revenue"))
                .isEqualByComparingTo(num(period, "accrued", "netRevenue"));
        assertThat(sum(productRows, "cogs"))
                .isEqualByComparingTo(num(period, "accrued", "netCogs"));
        assertThat(sum(productRows, "refundAmount"))
                .isEqualByComparingTo(num(period, "accrued", "refunds"));

        JsonNode categories = getJson("/api/v1/reports/profit/by-category",
                "from", from.toString(), "to", to.toString());
        assertThat(sum(StreamSupport.stream(categories.spliterator(), false).toList(), "margin"))
                .isEqualByComparingTo(num(period, "accrued", "salesProfit"));
    }

    @Test
    @DisplayName("by-season — an unknown customerId is 404 CUSTOMER_NOT_FOUND, not a 400 range error")
    void unknownCustomerOnBySeasonIsNotFound() throws Exception {
        long unknown = jdbc.queryForObject(
                "SELECT COALESCE(MAX(id), 0) + 1000 FROM customers", Long.class);

        mvc.perform(get("/api/v1/reports/profit/by-season")
                        .param("customerId", String.valueOf(unknown)))
                .andExpect(status().isNotFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
    }

    @Test
    @DisplayName("sort — an unrecognised field is 400 INVALID_SORT_FIELD naming the field, never a silently different ordering")
    void unrecognisedSortFieldIsRejected() throws Exception {
        mvc.perform(get("/api/v1/reports/profit/by-product").param("sort", "cost,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.code").value("INVALID_SORT_FIELD"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.message").value(org.hamcrest.Matchers.containsString("cost")));

        // Each endpoint has its own whitelist: a product field is not a customer field.
        mvc.perform(get("/api/v1/reports/profit/by-customer").param("sort", "margin,desc"))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.code").value("INVALID_SORT_FIELD"));

        // Whitelisted fields are served exactly as before.
        mvc.perform(get("/api/v1/reports/profit/by-product").param("sort", "revenue,asc"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/reports/profit/by-customer").param("sort", "totalContribution,desc"))
                .andExpect(status().isOk());
    }
}
