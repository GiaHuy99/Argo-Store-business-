package com.agrostore.reports.it;

import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.debt.it.DebtIntegrationTestBase;
import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.CreateSaleRequest;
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
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The cash-realized column (FIN-04, <b>D-F5c</b>) and TRD §6.6 invariants 4 and 5. D-F5c's whole
 * case table is encoded here: case A {@link #returnAfterThePaymentDoesNotMoveTheRealizedFigures},
 * case A′ {@link #theLastPaymentAfterADebtCreditedReturnRealizesTheRest}, case B
 * {@link #creditSalePaidInFullThenReturnedIsRealizedAtItsNetRevenue}, case C
 * {@link #cashSaleReturnedLaterStillOffsetsItsFullRefund}, case D
 * {@link #downPaymentPlusDebtCreditedReturnPlusPaymentRealizesOnlyTheCashCollected}.
 *
 * <p><b>Isolation.</b> Same arrangement as {@code ProfitSummaryIT}: the MySQL container, the
 * Spring context and the demo seeder are shared by the whole suite, so every case works in its
 * own long-past calendar month and asserts the month is empty first. B1 occupies 2019-01 and
 * 2019-03…06; this class owns <b>2019-07…10</b>, <b>2020-02…05</b> (B3 owns 2020-01),
 * <b>2020-06…10</b>, and <b>2021-02/03</b> for the two D-F5c cases that had no test before. Fixtures are built through the real services and
 * then backdated with SQL, because no service accepts a past date (and none should).
 */
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
class RealizedProfitIT extends DebtIntegrationTestBase {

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

    private static BigDecimal num(JsonNode node, String block, String field) {
        return node.get(block).get(field).decimalValue();
    }

    /** Nothing has ever been booked into this month, so exact totals below are meaningful. */
    private void assumeEmptyMonth(LocalDate from, LocalDate to) throws Exception {
        JsonNode before = summary(from, to);
        assertThat(num(before, "accrued", "grossRevenue")).isEqualByComparingTo("0");
        assertThat(num(before, "realized", "realizedRevenue")).isEqualByComparingTo("0");
        assertThat(num(before, "realized", "realizedCogs")).isEqualByComparingTo("0");
        assertThat(num(before, "realized", "recoveredOpeningBalance")).isEqualByComparingTo("0");
        assertThat(num(before, "realized", "interestCollected")).isEqualByComparingTo("0");
    }

    /** 10 kg of fertilizer at 20 000/kg = 200 000, entirely on credit (amountPaid = 0). */
    private SaleTransactionResponse sellTenKilosOnCredit(Long customerId) {
        List<Long> ids = fertilizer(5);
        return saleService.create(new CreateSaleRequest(
                List.of(line(ids.get(0), ids.get(2), "10")),
                customerId, BigDecimal.ZERO, null, null, null));
    }

    /** The same 10 kg paid at the counter — no {@code customer_debts} row at all. */
    private SaleTransactionResponse sellTenKilosForCash() {
        List<Long> ids = fertilizer(5);
        return saleService.create(sale(line(ids.get(0), ids.get(2), "10")));
    }

    private void backdateSale(Long saleId, LocalDateTime at) {
        jdbc.update("UPDATE sale_transactions SET created_at = ? WHERE id = ?", Timestamp.valueOf(at), saleId);
    }

    private void backdatePayment(Long paymentId, LocalDate paidOn) {
        jdbc.update("UPDATE debt_payments SET paid_on = ? WHERE id = ?", paidOn, paymentId);
    }

    /**
     * The frozen cost of a sale, from the per-line snapshot, rounded per line as §6.4 requires.
     * {@code cost_price_base} already holds the line's total cost, so it is not multiplied by the
     * quantity again.
     */
    private BigDecimal frozenCogs(Long saleId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(ROUND(cost_price_base, 2)), 0)
                FROM sale_line_items WHERE sale_id = ?
                """, BigDecimal.class, saleId);
    }

    /**
     * DEBT-08's {@code RETURN_CREDIT} ledger row of one return — what the refund took off the
     * principal instead of being paid out in cash. The realized column reads exactly this row, so
     * the fixtures assert it directly rather than trusting the refund amount.
     */
    private BigDecimal debtReduced(Long returnId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(ABS(l.principal_delta)), 0)
                FROM customer_debt_ledger l
                WHERE l.entry_type = 'RETURN_CREDIT' AND l.ref_type = 'RETURN' AND l.ref_id = ?
                """, BigDecimal.class, returnId);
    }

    private Long debtIdOfSale(Long saleId) {
        return jdbc.queryForObject("SELECT id FROM customer_debts WHERE origin_sale_id = ?", Long.class, saleId);
    }

    /**
     * Asserts the D16 money split a sale was actually stored with:
     * {@code total = prepaid_applied + amount_paid + debt_amount}. The cash/debt shares of D-F5a
     * are read straight off these columns, so the fixtures must prove them.
     */
    private void assertMoneySplit(Long saleId, String total, String paid, String prepaid, String debt) {
        List<BigDecimal> row = jdbc.queryForObject("""
                SELECT total_amount, amount_paid, prepaid_applied, debt_amount
                FROM sale_transactions WHERE id = ?
                """, (rs, i) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2),
                        rs.getBigDecimal(3), rs.getBigDecimal(4)), saleId);
        assertThat(row).isNotNull();
        assertThat(row.get(0)).isEqualByComparingTo(total);
        assertThat(row.get(1)).isEqualByComparingTo(paid);
        assertThat(row.get(2)).isEqualByComparingTo(prepaid);
        assertThat(row.get(3)).isEqualByComparingTo(debt);
        assertThat(row.get(1).add(row.get(2)).add(row.get(3))).isEqualByComparingTo(row.get(0));
    }

    /**
     * 10 kg at 20 000/kg = 200 000, part cash and part credit: {@code amountPaid} over the counter,
     * the rest on the customer's account.
     */
    private SaleTransactionResponse sellTenKilosPartCash(Long customerId, String amountPaid) {
        List<Long> ids = fertilizer(5);
        return saleService.create(new CreateSaleRequest(
                List.of(line(ids.get(0), ids.get(2), "10")),
                customerId, new BigDecimal(amountPaid), null, null, null));
    }

    private static BigDecimal share(BigDecimal amount, String paid, String principal) {
        return amount.multiply(new BigDecimal(paid))
                .divide(new BigDecimal(principal), 2, RoundingMode.HALF_UP);
    }

    @Test
    @DisplayName("§6.6/4 — realized revenue of one sale rises with the principal collected and never passes its net revenue")
    void realizedNeverExceedsTheSalesNetRevenue() throws Exception {
        LocalDate from = LocalDate.of(2019, 7, 1);
        LocalDate to = LocalDate.of(2019, 7, 31);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosOnCredit(customerId);
        backdateSale(saleResponse.id(), LocalDateTime.of(2019, 7, 5, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());

        // Half the principal paid ⇒ one cash event of 100 000. Revenue is the money itself; only
        // the cost is apportioned, by the sale's netCogs/netRevenue on the day of the payment.
        backdatePayment(pay(customerId, "100000.00", false).id(), LocalDate.of(2019, 7, 10));

        JsonNode half = summary(from, to);
        assertThat(num(half, "realized", "realizedRevenue")).isEqualByComparingTo("100000.00");
        assertThat(num(half, "realized", "realizedCogs"))
                .isEqualByComparingTo(share(cogs, "100000", "200000"));
        assertThat(num(half, "realized", "realizedSalesProfit")).isEqualByComparingTo(
                num(half, "realized", "realizedRevenue").subtract(num(half, "realized", "realizedCogs")));
        // Invariant 4, the point of the test: realized can approach the accrued figure, never pass it.
        assertThat(num(half, "realized", "realizedRevenue"))
                .isLessThan(num(half, "accrued", "netRevenue"));
        assertThat(num(half, "realized", "realizedCogs"))
                .isLessThan(num(half, "accrued", "netCogs"));

        backdatePayment(pay(customerId, "100000.00", false).id(), LocalDate.of(2019, 7, 20));

        JsonNode full = summary(from, to);
        assertThat(num(full, "realized", "realizedRevenue")).isEqualByComparingTo("200000.00");
        assertThat(num(full, "realized", "realizedCogs")).isEqualByComparingTo(cogs);
        assertThat(num(full, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(full, "accrued", "netRevenue"));
        assertThat(num(full, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(full, "accrued", "netCogs"));
        // Fully collected and no interest ⇒ the two columns meet exactly (§6.2).
        assertThat(num(full, "realized", "netProfit"))
                .isEqualByComparingTo(num(full, "accrued", "netProfit"));
        assertThat(num(full, "realized", "interestCollected"))
                .isEqualByComparingTo(num(full, "accrued", "interestCollected"));
        assertThat(num(full, "realized", "recoveredOpeningBalance")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("§6.6/5 — a payment and its reversal inside one period leave the realized column and interestCollected untouched")
    void reversalCancelsThePaymentExactly() throws Exception {
        LocalDate from = LocalDate.of(2019, 8, 1);
        LocalDate to = LocalDate.of(2019, 8, 31);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "2.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosOnCredit(customerId);
        backdateSale(saleResponse.id(), LocalDateTime.of(2019, 8, 3, 9, 0));
        accrue(customerId, debtIdOfSale(saleResponse.id()), "5000.00", today().minusDays(1));

        // 5 000 interest first, then 45 000 of principal (D10).
        DebtPaymentResponse payment = pay(customerId, "50000.00", false);
        backdatePayment(payment.id(), LocalDate.of(2019, 8, 10));

        JsonNode afterPayment = summary(from, to);
        assertThat(num(afterPayment, "realized", "realizedRevenue")).isEqualByComparingTo("45000.00");
        assertThat(num(afterPayment, "realized", "interestCollected")).isEqualByComparingTo("5000.00");
        assertThat(num(afterPayment, "realized", "realizedCogs")).isGreaterThan(BigDecimal.ZERO);

        paymentService.reverse(payment.id(), new ReversePaymentRequest("IT reversal"), key());
        // The reversal is dated by its own paid_on, which must land in the same period.
        jdbc.update("UPDATE debt_payments SET paid_on = ? WHERE reversal_of_id = ?",
                LocalDate.of(2019, 8, 12), payment.id());

        JsonNode afterReversal = summary(from, to);
        assertThat(num(afterReversal, "realized", "realizedRevenue")).isEqualByComparingTo("0");
        assertThat(num(afterReversal, "realized", "realizedCogs")).isEqualByComparingTo("0");
        assertThat(num(afterReversal, "realized", "realizedSalesProfit")).isEqualByComparingTo("0");
        assertThat(num(afterReversal, "realized", "recoveredOpeningBalance")).isEqualByComparingTo("0");
        assertThat(num(afterReversal, "realized", "interestCollected")).isEqualByComparingTo("0");
        assertThat(num(afterReversal, "realized", "netProfit")).isEqualByComparingTo("0");
        // Zero realized revenue ⇒ no margin at all, never 0 % (§6.4).
        assertThat(afterReversal.get("realized").get("marginPercent").isNull()).isTrue();
        // The accrued column never moved: the goods were still sold in this month.
        assertThat(num(afterReversal, "accrued", "netRevenue"))
                .isEqualByComparingTo(num(afterPayment, "accrued", "netRevenue"));
    }

    @Test
    @DisplayName("D-F5c case A — a return credited against the debt moves no cash: 100 000 collected stays 100 000 realized, and a window closing before the return reads the same")
    void returnAfterThePaymentDoesNotMoveTheRealizedFigures() throws Exception {
        LocalDate from = LocalDate.of(2019, 9, 1);
        LocalDate to = LocalDate.of(2019, 9, 30);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosOnCredit(customerId);
        backdateSale(saleResponse.id(), LocalDateTime.of(2019, 9, 2, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());

        backdatePayment(pay(customerId, "100000.00", false).id(), LocalDate.of(2019, 9, 10));

        JsonNode beforeReturn = summary(from, to);
        assertThat(num(beforeReturn, "realized", "realizedRevenue")).isEqualByComparingTo("100000.00");
        assertThat(num(beforeReturn, "realized", "realizedCogs"))
                .isEqualByComparingTo(share(cogs, "100000", "200000"));

        // 4 of the 10 kg come back on the 20th, after the payment of the 10th. 100 000 of principal
        // is still outstanding, so DEBT-08 credits the whole 80 000 refund against the debt and
        // hands over no money at all: debtReduced = 80 000, cashRefund = 0.
        SaleReturnResponse returnResponse = returnFourKilos(
                saleResponse, LocalDateTime.of(2019, 9, 20, 10, 0), "IT late return");
        assertThat(returnResponse.refundAmount()).isEqualByComparingTo("80000.00");
        assertThat(debtReduced(returnResponse.id())).isEqualByComparingTo("80000.00");

        // Closed-period reproducibility: a window that closes before the return is untouched by it.
        JsonNode closedWindow = summary(from, LocalDate.of(2019, 9, 15));
        assertThat(num(closedWindow, "accrued", "refunds")).isEqualByComparingTo("0");
        assertThat(num(closedWindow, "realized", "realizedRevenue")).isEqualByComparingTo("100000.00");
        assertThat(num(closedWindow, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(beforeReturn, "realized", "realizedCogs"));

        JsonNode afterReturn = summary(from, to);
        // The accrued column does move — the goods really came back in this month.
        assertThat(num(afterReturn, "accrued", "refunds")).isEqualByComparingTo(returnResponse.refundAmount());
        assertThat(num(afterReturn, "accrued", "netRevenue")).isEqualByComparingTo("120000.00");
        // D-F5c, the whole point of the rewrite: realized revenue is the cash received, and no cash
        // left the till, so nothing in the realized column moves. (D-F5b read 60 000 here — a 40 %
        // understatement of money the store is holding.)
        assertThat(num(afterReturn, "realized", "realizedRevenue")).isEqualByComparingTo("100000.00");
        assertThat(num(afterReturn, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(beforeReturn, "realized", "realizedCogs"));
        // Invariant 4 against the sale's new net revenue: 100 000 collected of 120 000 owed.
        assertThat(num(afterReturn, "realized", "realizedRevenue"))
                .isLessThan(num(afterReturn, "accrued", "netRevenue"));
    }

    @Test
    @DisplayName("D-F5c — a cash sale is 100 % realized on its sale date; recovered opening balance stays off sales profit")
    void cashSaleIsFullyRealizedAndOpeningBalanceIsItsOwnLine() throws Exception {
        LocalDate from = LocalDate.of(2019, 10, 1);
        LocalDate to = LocalDate.of(2019, 10, 31);
        assumeEmptyMonth(from, to);

        SaleTransactionResponse cashSale = sellTenKilosForCash();
        backdateSale(cashSale.id(), LocalDateTime.of(2019, 10, 5, 9, 0));
        BigDecimal cogs = frozenCogs(cashSale.id());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customer_debts WHERE origin_sale_id = ?",
                Long.class, cashSale.id())).isZero(); // no debt row: that is what makes it cash

        JsonNode cash = summary(from, to);
        assertThat(num(cash, "realized", "realizedRevenue")).isEqualByComparingTo("200000.00");
        assertThat(num(cash, "realized", "realizedCogs")).isEqualByComparingTo(cogs);
        assertThat(num(cash, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(cash, "accrued", "netRevenue"));

        // 300 000 recovered on an opening balance: its own line, and nothing anywhere else.
        Long customerId = customer(0, "0.00", "5000000.00");
        openingBalance(customerId, "1000000.00", today().minusDays(60), today().minusDays(60));
        backdatePayment(pay(customerId, "300000.00", false).id(), LocalDate.of(2019, 10, 15));

        JsonNode withOpening = summary(from, to);
        assertThat(num(withOpening, "realized", "recoveredOpeningBalance")).isEqualByComparingTo("300000.00");
        assertThat(num(withOpening, "realized", "realizedRevenue")).isEqualByComparingTo("200000.00");
        assertThat(num(withOpening, "realized", "realizedCogs")).isEqualByComparingTo(cogs);
        assertThat(num(withOpening, "realized", "realizedSalesProfit"))
                .isEqualByComparingTo(num(cash, "realized", "realizedSalesProfit"));
        assertThat(num(withOpening, "realized", "netProfit"))
                .isEqualByComparingTo(num(cash, "realized", "realizedSalesProfit"));
    }

    @Test
    @DisplayName("D-F5c — a part-cash sale realizes exactly the money taken at the counter, before any debt payment")
    void partCashSaleRealizesItsCashShareOnTheSaleDate() throws Exception {
        LocalDate from = LocalDate.of(2020, 5, 1);
        LocalDate to = LocalDate.of(2020, 5, 31);
        assumeEmptyMonth(from, to);

        // 200 000 sold: 80 000 handed over at the counter, 120 000 left on the account.
        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosPartCash(customerId, "80000.00");
        backdateSale(saleResponse.id(), LocalDateTime.of(2020, 5, 6, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());
        assertMoneySplit(saleResponse.id(), "200000.00", "80000.00", "0.00", "120000.00");

        // Not one debt payment has arrived; the 80 000 settlement event stands on its own.
        JsonNode afterSale = summary(from, to);
        assertThat(num(afterSale, "realized", "realizedRevenue")).isEqualByComparingTo("80000.00");
        assertThat(num(afterSale, "realized", "realizedCogs"))
                .isEqualByComparingTo(share(cogs, "80000", "200000"));
        assertThat(num(afterSale, "realized", "realizedSalesProfit")).isEqualByComparingTo(
                num(afterSale, "realized", "realizedRevenue")
                        .subtract(num(afterSale, "realized", "realizedCogs")));
        // Invariant 4 still holds: the credit part is not cash yet, so realized < accrued.
        assertThat(num(afterSale, "realized", "realizedRevenue"))
                .isLessThan(num(afterSale, "accrued", "netRevenue"));
        assertThat(num(afterSale, "realized", "realizedCogs"))
                .isLessThan(num(afterSale, "accrued", "netCogs"));
    }

    @Test
    @DisplayName("D-F5c — once its debt is collected the same part-cash sale is realized to exactly 100 % of its net revenue")
    void partCashSaleIsFullyRealizedOnceTheDebtIsPaid() throws Exception {
        LocalDate from = LocalDate.of(2020, 2, 1);
        LocalDate to = LocalDate.of(2020, 2, 29);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosPartCash(customerId, "80000.00");
        backdateSale(saleResponse.id(), LocalDateTime.of(2020, 2, 4, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());
        assertMoneySplit(saleResponse.id(), "200000.00", "80000.00", "0.00", "120000.00");

        // Cash events so far: 80 000 at the counter + 60 000 of principal = 140 000.
        backdatePayment(pay(customerId, "60000.00", false).id(), LocalDate.of(2020, 2, 10));
        JsonNode part = summary(from, to);
        assertThat(num(part, "realized", "realizedRevenue")).isEqualByComparingTo("140000.00");
        assertThat(num(part, "realized", "realizedRevenue"))
                .isLessThan(num(part, "accrued", "netRevenue"));

        // The rest of the principal arrives: 80 000 + 60 000 + 60 000 = the whole 200 000.
        backdatePayment(pay(customerId, "60000.00", false).id(), LocalDate.of(2020, 2, 20));

        JsonNode full = summary(from, to);
        assertThat(num(full, "realized", "realizedRevenue")).isEqualByComparingTo("200000.00");
        assertThat(num(full, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(full, "accrued", "netRevenue"));
        assertThat(num(full, "realized", "realizedCogs")).isEqualByComparingTo(
                share(cogs, "80000", "200000").add(share(cogs, "120000", "200000")));
        assertThat(num(full, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(full, "accrued", "netCogs"));
        // Invariant 4: equal, never above.
        assertThat(num(full, "realized", "realizedRevenue"))
                .isLessThanOrEqualTo(num(full, "accrued", "netRevenue"));
        assertThat(num(full, "realized", "netProfit"))
                .isEqualByComparingTo(num(full, "accrued", "netProfit"));
    }

    @Test
    @DisplayName("D-F5c — a sale settled entirely at the counter is one cash event: 100 % realized on its sale date")
    void pureCashSaleIsStillFullyRealizedOnTheSaleDate() throws Exception {
        LocalDate from = LocalDate.of(2020, 3, 1);
        LocalDate to = LocalDate.of(2020, 3, 31);
        assumeEmptyMonth(from, to);

        SaleTransactionResponse cashSale = sellTenKilosForCash();
        backdateSale(cashSale.id(), LocalDateTime.of(2020, 3, 7, 9, 0));
        BigDecimal cogs = frozenCogs(cashSale.id());
        assertMoneySplit(cashSale.id(), "200000.00", "200000.00", "0.00", "0.00");

        JsonNode cash = summary(from, to);
        assertThat(num(cash, "realized", "realizedRevenue")).isEqualByComparingTo("200000.00");
        assertThat(num(cash, "realized", "realizedCogs")).isEqualByComparingTo(cogs);
        assertThat(num(cash, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(cash, "accrued", "netRevenue"));
        assertThat(num(cash, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(cash, "accrued", "netCogs"));
    }

    @Test
    @DisplayName("D-F5c — a pure credit sale has no settlement event: it realizes only what the debt payments bring in")
    void pureCreditSaleRealizesOnlyItsDebtPayments() throws Exception {
        LocalDate from = LocalDate.of(2020, 4, 1);
        LocalDate to = LocalDate.of(2020, 4, 30);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosOnCredit(customerId);
        backdateSale(saleResponse.id(), LocalDateTime.of(2020, 4, 3, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());
        assertMoneySplit(saleResponse.id(), "200000.00", "0.00", "0.00", "200000.00");

        // Nothing paid: there is no cash event at all, so the column must read zero.
        JsonNode beforePayment = summary(from, to);
        assertThat(num(beforePayment, "realized", "realizedRevenue")).isEqualByComparingTo("0");
        assertThat(num(beforePayment, "realized", "realizedCogs")).isEqualByComparingTo("0");

        backdatePayment(pay(customerId, "100000.00", false).id(), LocalDate.of(2020, 4, 10));

        JsonNode half = summary(from, to);
        assertThat(num(half, "realized", "realizedRevenue")).isEqualByComparingTo("100000.00");
        assertThat(num(half, "realized", "realizedCogs"))
                .isEqualByComparingTo(share(cogs, "100000", "200000"));
    }

    /** The frozen cost of the goods a return brought back, by the §6.4 per-line rule (D-F10). */
    private BigDecimal cogsReversed(Long returnId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(ROUND(li.cost_price_base * r.base_qty_restored
                                          / NULLIF(li.base_qty_deducted, 0), 2)), 0)
                FROM sale_returns r
                JOIN sale_line_items li ON li.id = r.line_item_id
                WHERE r.id = ?
                """, BigDecimal.class, returnId);
    }

    /** Brings 4 of the 10 kg back and dates the return where the caller wants it. */
    private SaleReturnResponse returnFourKilos(SaleTransactionResponse sale, LocalDateTime at, String note) {
        SaleReturnResponse returned = returnService.create(new CreateReturnRequest(
                sale.id(), sale.lineItems().get(0).id(), bd("4"), note));
        jdbc.update("UPDATE sale_returns SET returned_at = ? WHERE id = ?",
                Timestamp.valueOf(at), returned.id());
        return returned;
    }

    @Test
    @DisplayName("D-F5c case B — a pure credit sale paid in full and only then returned: the refund is cash out, so realized revenue falls to its net revenue")
    void creditSalePaidInFullThenReturnedIsRealizedAtItsNetRevenue() throws Exception {
        LocalDate from = LocalDate.of(2020, 6, 1);
        LocalDate to = LocalDate.of(2020, 7, 31);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosOnCredit(customerId);
        backdateSale(saleResponse.id(), LocalDateTime.of(2020, 6, 3, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());
        assertMoneySplit(saleResponse.id(), "200000.00", "0.00", "0.00", "200000.00");

        // Paid off in June, in full: a single cash event of 200 000 on 2020-06-10.
        backdatePayment(pay(customerId, "200000.00", false).id(), LocalDate.of(2020, 6, 10));

        JsonNode paid = summary(from, to);
        assertThat(num(paid, "realized", "realizedRevenue")).isEqualByComparingTo("200000.00");
        assertThat(num(paid, "realized", "realizedCogs")).isEqualByComparingTo(cogs);

        // 4 of the 10 kg come back in July — a month after the money was collected.
        SaleReturnResponse returned = returnFourKilos(
                saleResponse, LocalDateTime.of(2020, 7, 15, 10, 0), "IT D-F5b late return");
        BigDecimal refund = returned.refundAmount();
        BigDecimal reversed = cogsReversed(returned.id());
        assertThat(refund).isEqualByComparingTo("80000.00");
        assertThat(debtReduced(returned.id())).isEqualByComparingTo("0");

        JsonNode after = summary(from, to);
        // The accrued column drops to the sale's net revenue, as it always did.
        assertThat(num(after, "accrued", "netRevenue")).isEqualByComparingTo("120000.00");
        assertThat(num(after, "accrued", "netCogs")).isEqualByComparingTo(cogs.subtract(reversed));
        // The debt was already settled, so DEBT-08 has no principal left to credit: debtReduced = 0
        // and the whole 80 000 is paid back in cash — a −80 000 event. 200 000 − 80 000 = 120 000.
        assertThat(num(after, "realized", "realizedRevenue")).isEqualByComparingTo("120000.00");
        assertThat(num(after, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(after, "accrued", "netRevenue"));
        assertThat(num(after, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(after, "accrued", "netCogs"));
        assertThat(num(after, "realized", "realizedSalesProfit"))
                .isEqualByComparingTo(num(after, "accrued", "salesProfit"));
        // No interest anywhere on this sale, so the two goods margins must read identically (D-F9).
        assertThat(num(after, "realized", "marginPercent"))
                .isEqualByComparingTo(num(after, "accrued", "marginPercent"));
    }

    @Test
    @DisplayName("D-F5c case C — a cash sale returned in a later period: the full refund is cash out")
    void cashSaleReturnedLaterStillOffsetsItsFullRefund() throws Exception {
        LocalDate from = LocalDate.of(2020, 8, 1);
        LocalDate to = LocalDate.of(2020, 9, 30);
        assumeEmptyMonth(from, to);

        SaleTransactionResponse cashSale = sellTenKilosForCash();
        backdateSale(cashSale.id(), LocalDateTime.of(2020, 8, 4, 9, 0));
        BigDecimal cogs = frozenCogs(cashSale.id());
        assertMoneySplit(cashSale.id(), "200000.00", "200000.00", "0.00", "0.00");
        // No debt row at all, so DEBT-08 cannot credit anything: the refund is cash, in full.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customer_debts WHERE origin_sale_id = ?",
                Long.class, cashSale.id())).isZero();

        SaleReturnResponse returned = returnFourKilos(
                cashSale, LocalDateTime.of(2020, 9, 12, 10, 0), "IT cash late return");
        BigDecimal reversed = cogsReversed(returned.id());
        assertThat(debtReduced(returned.id())).isEqualByComparingTo("0");

        JsonNode after = summary(from, to);
        assertThat(num(after, "realized", "realizedRevenue")).isEqualByComparingTo("120000.00");
        assertThat(num(after, "realized", "realizedCogs")).isEqualByComparingTo(cogs.subtract(reversed));
        assertThat(num(after, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(after, "accrued", "netRevenue"));
        assertThat(num(after, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(after, "accrued", "netCogs"));
    }

    @Test
    @DisplayName("D-F9 — marginPercent is a goods margin: both columns read the same percentage on a part-cash sale that collected interest")
    void marginPercentIsTheGoodsMarginInBothColumns() throws Exception {
        LocalDate from = LocalDate.of(2020, 10, 1);
        LocalDate to = LocalDate.of(2020, 10, 31);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "2.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosPartCash(customerId, "80000.00");
        backdateSale(saleResponse.id(), LocalDateTime.of(2020, 10, 5, 9, 0));
        assertMoneySplit(saleResponse.id(), "200000.00", "80000.00", "0.00", "120000.00");

        // 5 000 of interest accrued on the credit part, then 125 000 paid: interest first (D10),
        // then the whole 120 000 of principal, so the sale is 100 % realized in this month.
        accrue(customerId, debtIdOfSale(saleResponse.id()), "5000.00", today().minusDays(1));
        backdatePayment(pay(customerId, "125000.00", false).id(), LocalDate.of(2020, 10, 12));

        JsonNode node = summary(from, to);
        assertThat(num(node, "accrued", "interestCollected")).isEqualByComparingTo("5000.00");
        assertThat(num(node, "realized", "interestCollected"))
                .isEqualByComparingTo(num(node, "accrued", "interestCollected"));

        BigDecimal goodsMargin = num(node, "accrued", "salesProfit")
                .multiply(new BigDecimal("100"))
                .divide(num(node, "accrued", "netRevenue"), 2, RoundingMode.HALF_UP);
        BigDecimal withInterest = num(node, "accrued", "netProfit")
                .multiply(new BigDecimal("100"))
                .divide(num(node, "accrued", "netRevenue"), 2, RoundingMode.HALF_UP);

        // FIN-04: identical percentages. Impossible while interest sat in the numerator, because
        // §6.3 repeats the same interest figure in both columns over different denominators.
        assertThat(num(node, "accrued", "marginPercent")).isEqualByComparingTo(goodsMargin);
        assertThat(num(node, "realized", "marginPercent")).isEqualByComparingTo(goodsMargin);
        assertThat(num(node, "realized", "marginPercent"))
                .isEqualByComparingTo(num(node, "accrued", "marginPercent"));
        // And it really is a different number from the pre-D-F9 one, not a tautology.
        assertThat(goodsMargin).isNotEqualByComparingTo(withInterest);
        // netProfit still carries the interest — only the margin numerator lost it.
        assertThat(num(node, "accrued", "netProfit")).isEqualByComparingTo(
                num(node, "accrued", "salesProfit").add(num(node, "accrued", "interestCollected")));
    }

    @Test
    @DisplayName("D-F5c case A′ — the last payment after a debt-credited return brings the sale to exactly its net revenue (120 000)")
    void theLastPaymentAfterADebtCreditedReturnRealizesTheRest() throws Exception {
        LocalDate from = LocalDate.of(2021, 2, 1);
        LocalDate to = LocalDate.of(2021, 2, 28);
        assumeEmptyMonth(from, to);

        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosOnCredit(customerId);
        backdateSale(saleResponse.id(), LocalDateTime.of(2021, 2, 2, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());
        assertMoneySplit(saleResponse.id(), "200000.00", "0.00", "0.00", "200000.00");

        // 100 000 of the 200 000 principal.
        backdatePayment(pay(customerId, "100000.00", false).id(), LocalDate.of(2021, 2, 10));
        // 4 kg back on the 20th: 100 000 still outstanding, so all 80 000 is credited to the debt
        // and the customer owes 20 000. No cash moves.
        SaleReturnResponse returned = returnFourKilos(
                saleResponse, LocalDateTime.of(2021, 2, 20, 10, 0), "IT case A-prime return");
        assertThat(debtReduced(returned.id())).isEqualByComparingTo("80000.00");

        JsonNode beforeLastPayment = summary(from, to);
        assertThat(num(beforeLastPayment, "realized", "realizedRevenue")).isEqualByComparingTo("100000.00");

        // The last 20 000 settles the sale: 100 000 + 20 000 = 120 000, every đồng of it collected.
        backdatePayment(pay(customerId, "20000.00", false).id(), LocalDate.of(2021, 2, 25));

        JsonNode after = summary(from, to);
        assertThat(num(after, "realized", "realizedRevenue")).isEqualByComparingTo("120000.00");
        assertThat(num(after, "accrued", "netRevenue")).isEqualByComparingTo("120000.00");
        // Fully collected ⇒ the two columns meet to the cent, and the cost apportioned per event
        // (100 000 × cogs/200 000 on the 10th + 20 000 × 0.6·cogs/120 000 on the 25th) lands
        // exactly on the accrued net COGS.
        assertThat(num(after, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(after, "accrued", "netRevenue"));
        assertThat(num(after, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(after, "accrued", "netCogs"));
        assertThat(num(after, "realized", "realizedCogs"))
                .isEqualByComparingTo(cogs.subtract(cogsReversed(returned.id())));
        assertThat(num(after, "realized", "realizedSalesProfit"))
                .isEqualByComparingTo(num(after, "accrued", "salesProfit"));
        // The structural FIN-04 property: same percentage in both columns, no enforcement.
        assertThat(num(after, "realized", "marginPercent"))
                .isEqualByComparingTo(num(after, "accrued", "marginPercent"));
    }

    @Test
    @DisplayName("D-F5c case D — 40 000 down + 160 000 on credit, 80 000 returned to the debt, then 80 000 paid: exactly 120 000 realized, the case every ratio design got wrong")
    void downPaymentPlusDebtCreditedReturnPlusPaymentRealizesOnlyTheCashCollected() throws Exception {
        LocalDate from = LocalDate.of(2021, 3, 1);
        LocalDate to = LocalDate.of(2021, 3, 31);
        assumeEmptyMonth(from, to);

        // 200 000 sold: 40 000 over the counter, 160 000 on the account.
        Long customerId = customer(0, "0.00", "5000000.00");
        SaleTransactionResponse saleResponse = sellTenKilosPartCash(customerId, "40000.00");
        backdateSale(saleResponse.id(), LocalDateTime.of(2021, 3, 4, 9, 0));
        BigDecimal cogs = frozenCogs(saleResponse.id());
        assertMoneySplit(saleResponse.id(), "200000.00", "40000.00", "0.00", "160000.00");

        JsonNode afterSale = summary(from, to);
        assertThat(num(afterSale, "realized", "realizedRevenue")).isEqualByComparingTo("40000.00");

        // 4 kg back on the 10th: 160 000 outstanding, so the whole 80 000 refund is credited to the
        // debt (DEBT-08) and no money is handed back. 80 000 of principal is left.
        SaleReturnResponse returned = returnFourKilos(
                saleResponse, LocalDateTime.of(2021, 3, 10, 10, 0), "IT case D return");
        assertThat(returned.refundAmount()).isEqualByComparingTo("80000.00");
        assertThat(debtReduced(returned.id())).isEqualByComparingTo("80000.00");

        JsonNode afterReturn = summary(from, to);
        assertThat(num(afterReturn, "realized", "realizedRevenue")).isEqualByComparingTo("40000.00");

        // The customer clears the remaining 80 000 on the 20th.
        backdatePayment(pay(customerId, "80000.00", false).id(), LocalDate.of(2021, 3, 20));

        JsonNode after = summary(from, to);
        // 40 000 + 80 000 = 120 000 collected on a sale whose net revenue is 120 000. This is the
        // row that breaks every frozen-share design: scaling a cashShare of 0.2 and a debtShare of
        // 0.8 onto a denominator the debt-credited return shrank reports 136 000 — more money than
        // ever crossed the counter.
        assertThat(num(after, "realized", "realizedRevenue")).isEqualByComparingTo("120000.00");
        assertThat(num(after, "realized", "realizedRevenue")).isNotEqualByComparingTo("136000.00");
        assertThat(num(after, "accrued", "netRevenue")).isEqualByComparingTo("120000.00");
        assertThat(num(after, "realized", "realizedRevenue"))
                .isEqualByComparingTo(num(after, "accrued", "netRevenue"));
        // Cost apportioned per event: 40 000 × cogs/200 000 on the sale date + 80 000 ×
        // 0.6·cogs/120 000 on the 20th = 0.6 × cogs = the accrued net COGS.
        assertThat(num(after, "realized", "realizedCogs"))
                .isEqualByComparingTo(num(after, "accrued", "netCogs"));
        assertThat(num(after, "realized", "realizedCogs"))
                .isEqualByComparingTo(cogs.subtract(cogsReversed(returned.id())));
        assertThat(num(after, "realized", "marginPercent"))
                .isEqualByComparingTo(num(after, "accrued", "marginPercent"));
        assertThat(num(after, "realized", "recoveredOpeningBalance")).isEqualByComparingTo("0");
    }
}
