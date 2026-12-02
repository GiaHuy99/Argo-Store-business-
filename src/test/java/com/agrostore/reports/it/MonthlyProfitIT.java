package com.agrostore.reports.it;

import com.agrostore.debt.it.DebtIntegrationTestBase;
import com.agrostore.expenses.api.dto.MonthlyExpenseLineRequest;
import com.agrostore.expenses.api.dto.MonthlyExpenseRequest;
import com.agrostore.expenses.service.IMonthlyExpenseService;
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
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * FIN-10 slice of the profit summary: the {@code operating} block and {@code netProfitForMonth}
 * (contract §E and §F), end to end through the real services against seeded sales and seeded
 * expense rows.
 *
 * <p><b>Isolation</b> follows {@link ProfitSummaryIT}: the MySQL container and the Spring context
 * are shared by the whole suite, so every case works in its own long-past calendar month (2017,
 * untouched by any other report test), asserts the month is empty first, and deletes any expense
 * record for its months before seeding. Fixtures go through the real services and are then
 * backdated with SQL, because no service accepts a past timestamp (and must not).
 */
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
class MonthlyProfitIT extends DebtIntegrationTestBase {

    /** The configured default of {@code agrostore.reports.revenue-allowance-rate} (D-X6). */
    private static final BigDecimal ALLOWANCE_RATE = new BigDecimal("0.02");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired IMonthlyExpenseService expenseService;

    private JsonNode summary(LocalDate from, LocalDate to) throws Exception {
        String body = mvc.perform(get("/api/v1/reports/profit/summary")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static BigDecimal num(JsonNode node, String block, String field) {
        return node.get(block).get(field).decimalValue();
    }

    /** Asserts nothing else has ever been booked into this period, so exact totals are meaningful. */
    private void assumeEmptyPeriod(LocalDate from, LocalDate to) throws Exception {
        JsonNode before = summary(from, to);
        assertThat(num(before, "accrued", "grossRevenue")).isEqualByComparingTo("0");
        assertThat(num(before, "accrued", "grossCogs")).isEqualByComparingTo("0");
        assertThat(num(before, "accrued", "interestCollected")).isEqualByComparingTo("0");
        assertThat(num(before, "losses", "shrinkageCost")).isEqualByComparingTo("0");
    }

    /** Removes any expense record for the months in the range, so the seed below is the whole truth. */
    private void clearExpenses(YearMonth first, YearMonth last) {
        for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
            jdbc.update("DELETE FROM monthly_operating_expenses WHERE period_month = ?",
                    month.toString());
        }
    }

    /** Seeds one month's expenses through the real write path. */
    private void seedExpenses(YearMonth month, String electricity, String... labelAmountPairs) {
        List<MonthlyExpenseLineRequest> lines = new ArrayList<>();
        for (int i = 0; i < labelAmountPairs.length; i += 2) {
            lines.add(new MonthlyExpenseLineRequest(labelAmountPairs[i],
                    new BigDecimal(labelAmountPairs[i + 1])));
        }
        expenseService.upsert(month, new MonthlyExpenseRequest(new BigDecimal(electricity),
                "IT seed", lines));
    }

    /** 10 kg of fertilizer sold loose at 20 000/kg, booked into {@code at}. */
    private SaleTransactionResponse sellTenKilosOn(LocalDateTime at) {
        List<Long> ids = fertilizer(5);
        SaleTransactionResponse response = saleService.create(sale(line(ids.get(0), ids.get(2), "10")));
        jdbc.update("UPDATE sale_transactions SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(at), response.id());
        return response;
    }

    /** The frozen cost of a sale, straight from the per-line snapshot (TRD §6.4), as ProfitSummaryIT reads it. */
    private BigDecimal frozenCogs(Long saleId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(ROUND(cost_price_base, 2)), 0)
                FROM sale_line_items WHERE sale_id = ?
                """, BigDecimal.class, saleId);
    }

    @Test
    @DisplayName("§E/§F — a single month returns operating and netProfitForMonth, to the cent")
    void singleMonthReturnsTheNewFiguresToTheCent() throws Exception {
        LocalDate from = LocalDate.of(2017, 4, 1);
        LocalDate to = LocalDate.of(2017, 4, 30);
        assumeEmptyPeriod(from, to);
        clearExpenses(YearMonth.of(2017, 4), YearMonth.of(2017, 4));

        SaleTransactionResponse saleResponse = sellTenKilosOn(LocalDateTime.of(2017, 4, 15, 9, 30));
        BigDecimal netCogs = frozenCogs(saleResponse.id());
        seedExpenses(YearMonth.of(2017, 4), "380000",
                "Tiền thuê mặt bằng", "4000000", "Xăng xe", "150000");

        JsonNode node = summary(from, to);
        JsonNode operating = node.get("operating");

        // The block, field by field (contract §E).
        assertThat(operating.get("electricityCost").decimalValue()).isEqualByComparingTo("380000.00");
        assertThat(operating.get("otherExpenses").decimalValue()).isEqualByComparingTo("4150000.00");
        assertThat(operating.get("allowanceRatePercent").decimalValue()).isEqualByComparingTo("2.00");
        assertThat(operating.get("monthsCovered").asInt()).isEqualTo(1);
        assertThat(operating.get("singleMonth").asBoolean()).isTrue();
        assertThat(operating.get("coversWholeMonths").asBoolean()).isTrue();
        assertThat(operating.get("months").size()).isEqualTo(1);
        assertThat(operating.get("months").get(0).get("periodMonth").asText()).isEqualTo("2017-04");

        // The allowance is 2 % of the very netRevenue printed above it on the dashboard.
        BigDecimal netRevenue = num(node, "accrued", "netRevenue");
        assertThat(netRevenue).isEqualByComparingTo("200000.00");
        BigDecimal allowance = operating.get("revenueAllowanceLoss").decimalValue();
        assertThat(allowance).isEqualByComparingTo(
                netRevenue.multiply(ALLOWANCE_RATE).setScale(2, java.math.RoundingMode.HALF_UP));
        assertThat(allowance).isEqualByComparingTo("4000.00");

        // contract §F, hand-computed: 200 000 − COGS − 4 150 000 − 4 000 − 380 000.
        BigDecimal expected = netRevenue
                .subtract(netCogs)
                .subtract(new BigDecimal("4150000.00"))
                .subtract(allowance)
                .subtract(new BigDecimal("380000.00"))
                .setScale(2, java.math.RoundingMode.HALF_UP);
        assertThat(num(node, "accrued", "netCogs")).isEqualByComparingTo(netCogs);
        assertThat(node.get("netProfitForMonth").decimalValue()).isEqualByComparingTo(expected);
        // A month whose expenses exceed its goods margin is a loss, rendered as a negative number.
        assertThat(node.get("netProfitForMonth").decimalValue().signum()).isNegative();
        // It is NOT netProfitAfterLosses minus expenses (contract §F).
        assertThat(node.get("netProfitForMonth").decimalValue())
                .isNotEqualByComparingTo(node.get("netProfitAfterLosses").decimalValue());
    }

    @Test
    @DisplayName("§F — changing the month's electricity moves netProfitForMonth and no other field")
    void electricityEditMovesOnlyTheBottomLine() throws Exception {
        LocalDate from = LocalDate.of(2017, 6, 1);
        LocalDate to = LocalDate.of(2017, 6, 30);
        YearMonth month = YearMonth.of(2017, 6);
        assumeEmptyPeriod(from, to);
        clearExpenses(month, month);

        sellTenKilosOn(LocalDateTime.of(2017, 6, 12, 10, 0));
        seedExpenses(month, "380000", "Tiền thuê mặt bằng", "4000000");
        JsonNode before = summary(from, to);

        seedExpenses(month, "900000", "Tiền thuê mặt bằng", "4000000");
        JsonNode after = summary(from, to);

        // The bottom line moved by exactly the extra electricity, in the right direction.
        assertThat(after.get("netProfitForMonth").decimalValue())
                .isEqualByComparingTo(before.get("netProfitForMonth").decimalValue()
                        .subtract(new BigDecimal("520000.00")));

        // Nothing else moved: every other top-level member is byte-identical JSON.
        for (String field : List.of("from", "to", "accrued", "realized", "interest", "losses",
                "netProfitAfterLosses")) {
            assertThat(after.get(field).toString()).as("top-level field %s", field)
                    .isEqualTo(before.get(field).toString());
        }
        // And inside operating, only electricityCost (and its per-month echo) changed.
        JsonNode operatingBefore = before.get("operating");
        JsonNode operatingAfter = after.get("operating");
        for (String field : List.of("otherExpenses", "revenueAllowanceLoss", "allowanceRatePercent",
                "monthsCovered", "singleMonth", "coversWholeMonths")) {
            assertThat(operatingAfter.get(field).toString()).as("operating.%s", field)
                    .isEqualTo(operatingBefore.get(field).toString());
        }
        assertThat(operatingAfter.get("electricityCost").decimalValue()).isEqualByComparingTo("900000.00");
        assertThat(operatingAfter.get("months").get(0).get("electricityCost").decimalValue())
                .isEqualByComparingTo("900000.00");
        assertThat(operatingAfter.get("months").get(0).get("otherExpenses").toString())
                .isEqualTo(operatingBefore.get("months").get(0).get("otherExpenses").toString());
    }

    @Test
    @DisplayName("D-X8 — a multi-month period sums every touched month, whole months, no pro-rating")
    void multiMonthPeriodSumsEveryTouchedMonth() throws Exception {
        LocalDate from = LocalDate.of(2017, 8, 1);
        LocalDate to = LocalDate.of(2017, 10, 31);
        assumeEmptyPeriod(from, to);
        clearExpenses(YearMonth.of(2017, 8), YearMonth.of(2017, 10));

        // August and October have records; September deliberately has none.
        seedExpenses(YearMonth.of(2017, 8), "100000", "Nước", "50000");
        seedExpenses(YearMonth.of(2017, 10), "200000", "Internet", "25000");

        JsonNode operating = summary(from, to).get("operating");

        assertThat(operating.get("electricityCost").decimalValue()).isEqualByComparingTo("300000.00");
        assertThat(operating.get("otherExpenses").decimalValue()).isEqualByComparingTo("75000.00");
        // monthsCovered counts the calendar months the period touches, not the months with data:
        // September is covered even though its bill has not been entered yet.
        assertThat(operating.get("monthsCovered").asInt()).isEqualTo(3);
        assertThat(operating.get("singleMonth").asBoolean()).isFalse();
        assertThat(operating.get("coversWholeMonths").asBoolean()).isTrue();
        assertThat(operating.get("months").size()).isEqualTo(2);
        assertThat(List.of(operating.get("months").get(0).get("periodMonth").asText(),
                operating.get("months").get(1).get("periodMonth").asText()))
                .containsExactly("2017-08", "2017-10");

        // A period that does not start on the 1st still takes whole months — the flag says so.
        JsonNode partial = summary(LocalDate.of(2017, 8, 5), LocalDate.of(2017, 10, 20))
                .get("operating");
        assertThat(partial.get("coversWholeMonths").asBoolean()).isFalse();
        assertThat(partial.get("monthsCovered").asInt()).isEqualTo(3);
        assertThat(partial.get("electricityCost").decimalValue()).isEqualByComparingTo("300000.00");
        assertThat(partial.get("otherExpenses").decimalValue()).isEqualByComparingTo("75000.00");
    }

    @Test
    @DisplayName("§E — a period with no expense record is zeros and an empty list, never nulls")
    void periodWithNoExpenseRecordIsZeros() throws Exception {
        LocalDate from = LocalDate.of(2017, 12, 1);
        LocalDate to = LocalDate.of(2017, 12, 31);
        assumeEmptyPeriod(from, to);
        clearExpenses(YearMonth.of(2017, 12), YearMonth.of(2017, 12));

        JsonNode node = summary(from, to);
        JsonNode operating = node.get("operating");

        for (String field : List.of("electricityCost", "otherExpenses", "revenueAllowanceLoss")) {
            assertThat(operating.get(field).isNull()).as("operating.%s is not null", field).isFalse();
            assertThat(operating.get(field).decimalValue()).as("operating.%s", field)
                    .isEqualByComparingTo("0.00");
        }
        assertThat(operating.get("months").size()).isZero();
        assertThat(operating.get("monthsCovered").asInt()).isEqualTo(1);
        assertThat(operating.get("allowanceRatePercent").decimalValue()).isEqualByComparingTo("2.00");

        // With no expenses at all the bottom line is exactly the goods margin — 0.00 here, and
        // never null (only marginPercent is nullable in this module).
        assertThat(node.get("netProfitForMonth").isNull()).isFalse();
        assertThat(node.get("netProfitForMonth").decimalValue())
                .isEqualByComparingTo(num(node, "accrued", "salesProfit"));
    }
}
