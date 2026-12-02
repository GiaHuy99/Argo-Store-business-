package com.agrostore.debt.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * STEP 8 — the HTTP contract of the debt module: every endpoint of contracts §F, the exact
 * JSON field names of §F/§G (asserted as whole key sets, so an extra or renamed field fails
 * the test), the status + {@code code} table, and the {@code Idempotency-Key} rules.
 */
@AutoConfigureMockMvc
// CRITICAL-S1 gave the money endpoints a role matrix (write-off and reconcile need ADMIN;
// reversal, opening balance and waivers need ADMIN or MANAGER). This class asserts the HTTP
// *contract*, so it authenticates as the owner; DebtAuthorizationIT asserts the refusals.
@WithMockUser(roles = {"USER", "MANAGER", "ADMIN"})
class DebtApiIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private static MockHttpServletRequestBuilder postJson(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static Set<String> fields(JsonNode node) {
        return StreamSupport.stream(((Iterable<String>) node::fieldNames).spliterator(), false)
                .collect(Collectors.toSet());
    }

    /** A customer with one overdue debt carrying accrued interest. */
    private Long customerWithDebt() {
        Long customerId = customer(0, "2.00", "5000000.00");
        Long debtId = openingBalance(customerId, "1000000.00",
                LocalDate.now().minusDays(40), LocalDate.now().minusDays(40));
        accrue(customerId, debtId, "20000.00", LocalDate.now().minusDays(10));
        return customerId;
    }

    // ── DEBT-03 payments ──────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /debt-payments: 400 without the header, 201 then 200 replay, §F field names")
    void paymentContract() throws Exception {
        Long customerId = customerWithDebt();
        String payment = "{\"customerId\":" + customerId + ",\"amount\":100000.00,"
                + "\"method\":\"CASH\",\"note\":\"thu một phần\"}";

        mvc.perform(postJson("/api/v1/debt-payments", payment))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_MISSING"));

        String k = key();
        MvcResult created = mvc.perform(postJson("/api/v1/debt-payments", payment)
                        .header("Idempotency-Key", k))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.interestPaid").value(20000.00))
                .andExpect(jsonPath("$.principalPaid").value(80000.00))
                .andExpect(jsonPath("$.isReversal").value(false))
                .andReturn();

        JsonNode receipt = body(created);
        assertThat(fields(receipt)).containsExactlyInAnyOrder(
                "id", "paymentRef", "customerId", "customerName", "amount", "interestPaid",
                "principalPaid", "prepaidAmount", "method", "paidOn", "note", "isReversal",
                "reversalOfId", "reversedById", "allocations");
        assertThat(fields(receipt.get("allocations").get(0)))
                .containsExactlyInAnyOrder("debtId", "interestPaid", "principalPaid");
        assertThat(receipt.get("paymentRef").asText()).startsWith("PAY-");

        long id = receipt.get("id").asLong();
        mvc.perform(postJson("/api/v1/debt-payments", payment).header("Idempotency-Key", k))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        mvc.perform(get("/api/v1/debt-payments/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentRef").value(receipt.get("paymentRef").asText()));
        mvc.perform(get("/api/v1/debt-payments").param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(id))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @DisplayName("Overpaying needs allowPrepayment: 400 PAYMENT_EXCEEDS_DEBT, then 201 with store credit")
    void overpayGoesThroughTheHandler() throws Exception {
        Long customerId = customer(0, "0.00");
        openingBalance(customerId, "100000.00", LocalDate.now(), LocalDate.now());

        mvc.perform(postJson("/api/v1/debt-payments",
                        "{\"customerId\":" + customerId + ",\"amount\":150000.00}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_DEBT"));

        mvc.perform(postJson("/api/v1/debt-payments",
                        "{\"customerId\":" + customerId + ",\"amount\":150000.00,"
                                + "\"allowPrepayment\":true}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.prepaidAmount").value(50000.00));

        mvc.perform(get("/api/v1/customers/{id}/debt", customerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.storeCredit").value(50000.00));
    }

    // ── DEBT-07 reversal ──────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /debt-payments/{id}/reverse: 201, second → 422, unknown → 404")
    void reversalContract() throws Exception {
        Long customerId = customerWithDebt();
        MvcResult paid = mvc.perform(postJson("/api/v1/debt-payments",
                        "{\"customerId\":" + customerId + ",\"amount\":50000.00}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isCreated()).andReturn();
        long paymentId = body(paid).get("id").asLong();

        mvc.perform(postJson("/api/v1/debt-payments/" + paymentId + "/reverse",
                        "{\"reason\":\"ghi sai phiếu\"}").header("Idempotency-Key", key()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isReversal").value(true))
                .andExpect(jsonPath("$.reversalOfId").value(paymentId));

        mvc.perform(postJson("/api/v1/debt-payments/" + paymentId + "/reverse",
                        "{\"reason\":\"ghi sai phiếu lần hai\"}").header("Idempotency-Key", key()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_REVERSED"));

        mvc.perform(postJson("/api/v1/debt-payments/99999999/reverse", "{\"reason\":\"x\"}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }

    // ── DEBT-04 summary, DEBT-02 ledger, per-debt list ────────────────────────

    @Test
    @DisplayName("GET /customers/{id}/debt, /debt/ledger and /debts: §G field names")
    void summaryLedgerAndDebts() throws Exception {
        Long customerId = customerWithDebt();

        JsonNode summary = body(mvc.perform(get("/api/v1/customers/{id}/debt", customerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value(1000000.00))
                .andExpect(jsonPath("$.interest").value(20000.00))
                .andExpect(jsonPath("$.balance").value(1020000.00))
                .andExpect(jsonPath("$.openDebtCount").value(1))
                .andReturn());
        assertThat(fields(summary)).containsExactlyInAnyOrder(
                "customerId", "customerName", "phone", "balance", "principal", "interest",
                "prepaid", "storeCredit", "overdueAmount", "daysOverdue", "oldestUnpaidDate",
                "creditLimit", "remainingCredit", "openDebtCount", "lastPaymentOn",
                "lastPaymentAmount");
        assertThat(summary.get("daysOverdue").asLong()).isGreaterThan(0);

        JsonNode ledger = body(mvc.perform(get("/api/v1/customers/{id}/debt/ledger", customerId)
                        .param("size", "50"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(fields(ledger)).containsExactlyInAnyOrder(
                "content", "page", "size", "totalElements", "totalPages");
        assertThat(fields(ledger.get("content").get(0))).containsExactlyInAnyOrder(
                "id", "entryType", "amount", "balanceAfter", "principalDelta", "interestDelta",
                "prepaidDelta", "debtId", "refType", "refId", "rateApplied", "daysAccrued",
                "occurredAt", "note");
        // newest first (§F)
        assertThat(ledger.get("content").get(0).get("entryType").asText())
                .isEqualTo("INTEREST_ACCRUED");

        mvc.perform(get("/api/v1/customers/{id}/debt/ledger", customerId)
                        .param("type", "OPENING_BALANCE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].entryType").value("OPENING_BALANCE"));

        mvc.perform(get("/api/v1/customers/{id}/debts", customerId).param("status", "OPEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].principalRemaining").value(1000000.00))
                .andExpect(jsonPath("$[0].interestRemaining").value(20000.00))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].graceDaysGranted").value(0));
        mvc.perform(get("/api/v1/customers/{id}/debts", customerId).param("status", "SETTLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // ── DEBT-10 statement ─────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /customers/{id}/debt/statement: opening balance, running balance, period totals")
    void statementContract() throws Exception {
        Long customerId = customerWithDebt();
        mvc.perform(postJson("/api/v1/debt-payments",
                        "{\"customerId\":" + customerId + ",\"amount\":20000.00}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isCreated());

        JsonNode statement = body(mvc.perform(get("/api/v1/customers/{id}/debt/statement", customerId)
                        .param("from", LocalDate.now().minusDays(60).toString())
                        .param("to", LocalDate.now().toString()))
                .andExpect(status().isOk())
                .andReturn());

        assertThat(fields(statement)).containsExactlyInAnyOrder(
                "customerId", "customerName", "from", "to", "openingBalance", "closingBalance",
                "totalSaleDebt", "totalOpeningBalance", "totalInterestAccrued", "totalPayments",
                "totalWriteOff", "totalReturnCredit", "totalPrepaidApplied", "lines");
        assertThat(statement.get("openingBalance").asDouble()).isZero();
        assertThat(statement.get("totalOpeningBalance").asDouble()).isEqualTo(1_000_000.00);
        assertThat(statement.get("totalInterestAccrued").asDouble()).isEqualTo(20_000.00);
        assertThat(statement.get("totalPayments").asDouble()).isEqualTo(20_000.00);
        assertThat(statement.get("closingBalance").asDouble()).isEqualTo(1_000_000.00);
        // oldest first, running balance per line
        JsonNode lines = statement.get("lines");
        assertThat(lines.get(0).get("entry").get("entryType").asText()).isEqualTo("OPENING_BALANCE");
        assertThat(lines.get(0).get("runningBalance").asDouble()).isEqualTo(1_000_000.00);
        assertThat(lines.get(2).get("runningBalance").asDouble()).isEqualTo(1_000_000.00);
    }

    // ── DEBT-09 opening balance ───────────────────────────────────────────────

    @Test
    @DisplayName("POST /customers/{id}/debt/opening-balance: 201, replay 200, key required")
    void openingBalanceContract() throws Exception {
        Long customerId = customer(30, "1.50");
        String request = "{\"amount\":500000.00,\"openedOn\":\""
                + LocalDate.now().minusDays(10) + "\",\"note\":\"nợ cũ sổ tay\"}";

        mvc.perform(postJson("/api/v1/customers/" + customerId + "/debt/opening-balance", request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_MISSING"));

        String k = key();
        MvcResult created = mvc.perform(
                        postJson("/api/v1/customers/" + customerId + "/debt/opening-balance", request)
                                .header("Idempotency-Key", k))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originType").value("OPENING_BALANCE"))
                .andExpect(jsonPath("$.graceDaysGranted").value(30))
                .andExpect(jsonPath("$.openedOn").value(LocalDate.now().minusDays(10).toString()))
                .andExpect(jsonPath("$.dueDate").value(LocalDate.now().plusDays(20).toString()))
                .andReturn();

        mvc.perform(postJson("/api/v1/customers/" + customerId + "/debt/opening-balance", request)
                        .header("Idempotency-Key", k))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(body(created).get("id").asLong()));
    }

    // ── DEBT-12 write-off ─────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /customers/{id}/debt/write-off: 201 with the target, no reason → 400, too much → 400")
    void writeOffContract() throws Exception {
        Long customerId = customerWithDebt();
        Long debtId = debtRepository.findByCustomerIdOrderByIdAsc(customerId).get(0).getId();

        mvc.perform(postJson("/api/v1/customers/" + customerId + "/debt/write-off",
                        "{\"debtId\":" + debtId + ",\"target\":\"INTEREST\",\"amount\":5000.00}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid request content."));

        mvc.perform(postJson("/api/v1/customers/" + customerId + "/debt/write-off",
                        "{\"debtId\":" + debtId + ",\"target\":\"INTEREST\",\"amount\":999999.00,"
                                + "\"reason\":\"miễn lãi cho khách quen\"}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WRITE_OFF_EXCEEDS_REMAINDER"));

        mvc.perform(postJson("/api/v1/customers/" + customerId + "/debt/write-off",
                        "{\"debtId\":" + debtId + ",\"target\":\"INTEREST\",\"amount\":20000.00,"
                                + "\"reason\":\"miễn lãi cho khách quen\"}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.target").value("INTEREST"))
                .andExpect(jsonPath("$.amount").value(20000.00))
                .andExpect(jsonPath("$.interestRemaining").value(0))
                .andExpect(jsonPath("$.principalRemaining").value(1000000.00));
    }

    // ── DEBT-13 waivers ───────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /debt/interest-waivers: ALL needs confirmAll, reason mandatory, list + revoke")
    void waiverContract() throws Exception {
        Long customerId = customerWithDebt();
        String window = "\"fromDate\":\"" + LocalDate.now() + "\",\"toDate\":\""
                + LocalDate.now().plusDays(30) + "\"";

        mvc.perform(postJson("/api/v1/debt/interest-waivers",
                        "{\"scope\":\"ALL\"," + window + ",\"reason\":\"bão lụt\"}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WAIVER_CONFIRMATION_REQUIRED"));

        mvc.perform(postJson("/api/v1/debt/interest-waivers",
                        "{\"scope\":\"CUSTOMER\",\"customerId\":" + customerId + "," + window + "}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid request content."));

        MvcResult created = mvc.perform(postJson("/api/v1/debt/interest-waivers",
                        "{\"scope\":\"CUSTOMER\",\"customerId\":" + customerId + "," + window
                                + ",\"reason\":\"mất mùa\"}")
                        .header("Idempotency-Key", key()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.scope").value("CUSTOMER"))
                .andExpect(jsonPath("$.interestForgone").value(0))
                .andReturn();
        JsonNode waiver = body(created);
        assertThat(fields(waiver)).containsExactlyInAnyOrder(
                "id", "scope", "customerId", "debtId", "fromDate", "toDate", "effectiveToDate",
                "reason", "interestForgone", "interestWrittenOff", "writeOffEntryId", "revokedOn",
                "revokedReason");
        long waiverId = waiver.get("id").asLong();

        mvc.perform(get("/api/v1/debt/interest-waivers")
                        .param("customerId", customerId.toString())
                        .param("activeOn", LocalDate.now().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(waiverId));

        mvc.perform(postJson("/api/v1/debt/interest-waivers/" + waiverId + "/revoke",
                        "{\"reason\":\"khách đã bán được lúa\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedOn").value(LocalDate.now().toString()));
        mvc.perform(postJson("/api/v1/debt/interest-waivers/" + waiverId + "/revoke",
                        "{\"reason\":\"lần hai\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WAIVER_ALREADY_REVOKED"));
        mvc.perform(postJson("/api/v1/debt/interest-waivers/999999/revoke", "{\"reason\":\"x\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WAIVER_NOT_FOUND"));
    }

    // ── DEBT-04 lookup, DEBT-11 overdue, D5 reconcile ─────────────────────────

    @Test
    @DisplayName("GET /debt/lookup: matches phone, at most 10 hits, balance + overdue per hit")
    void lookupContract() throws Exception {
        Long customerId = customerWithDebt();
        String phone = customerRepository.findById(customerId).orElseThrow().getPhone();

        JsonNode hits = body(mvc.perform(get("/api/v1/debt/lookup").param("q", phone))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].customerId").value(customerId))
                .andExpect(jsonPath("$[0].balance").value(1020000.00))
                .andExpect(jsonPath("$[0].overdueAmount").value(1020000.00))
                .andReturn());
        assertThat(fields(hits.get(0))).containsExactlyInAnyOrder(
                "customerId", "customerName", "phone", "balance", "storeCredit",
                "overdueAmount", "daysOverdue", "overdueSince");
        assertThat(hits.get(0).get("daysOverdue").asLong()).isEqualTo(40);

        mvc.perform(get("/api/v1/debt/lookup").param("q", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("GET /debt/overdue: biggest first, harvest window joined, minDaysOverdue filters")
    void overdueContract() throws Exception {
        Long big = customer(0, "0.00");
        openingBalance(big, "9000000.00", LocalDate.now().minusDays(3),
                LocalDate.now().minusDays(3));

        JsonNode page = body(mvc.perform(get("/api/v1/debt/overdue")
                        .param("size", "200").param("harvestMonthsAhead", "2"))
                .andExpect(status().isOk())
                .andReturn());
        // §F: sorted by overdue amount descending. Asserted as a property of the page, so
        // other tests' customers in the same container cannot make it flaky.
        List<Double> amounts = StreamSupport.stream(page.get("content").spliterator(), false)
                .map(node -> node.get("overdueAmount").asDouble()).toList();
        assertThat(amounts).isSortedAccordingTo((a, b) -> Double.compare(b, a));

        JsonNode row = StreamSupport.stream(page.get("content").spliterator(), false)
                .filter(node -> node.get("customerId").asLong() == big)
                .findFirst().orElseThrow();
        assertThat(fields(row)).containsExactlyInAnyOrder(
                "customerId", "customerName", "phone", "balance", "overdueAmount", "daysOverdue",
                "oldestOverdueDueDate", "overdueDebtCount", "harvestSoon", "harvestMonthsAhead",
                "crops");
        assertThat(row.get("overdueAmount").asDouble()).isEqualTo(9_000_000.00);
        assertThat(row.get("daysOverdue").asLong()).isEqualTo(3);
        assertThat(row.get("harvestSoon").asBoolean()).isFalse();

        // a debt 3 days past due is out of an "at least 4 days overdue" list
        JsonNode filtered = body(mvc.perform(get("/api/v1/debt/overdue")
                        .param("size", "200").param("minDaysOverdue", "4"))
                .andExpect(status().isOk())
                .andReturn());
        List<String> filteredIds = StreamSupport.stream(filtered.get("content").spliterator(), false)
                .map(node -> node.get("customerId").asText()).toList();
        assertThat(filteredIds).doesNotContain(big.toString());
    }

    @Test
    @DisplayName("GET /debt/reconcile: 200 and read-only — a seeded divergence is reported")
    void reconcileContract() throws Exception {
        Long customerId = customerWithDebt();
        jdbc.update("UPDATE customers SET debt_principal = debt_principal + 7 WHERE id = ?",
                customerId);

        // HIGH-3 made the report paged over the candidate customers, so the contract test
        // walks the pages instead of asking for an unbounded list.
        JsonNode row = null;
        for (int page = 0; page < 20 && row == null; page++) {
            JsonNode envelope = body(mvc.perform(get("/api/v1/debt/reconcile")
                            .param("page", String.valueOf(page)).param("size", "500"))
                    .andExpect(status().isOk())
                    .andReturn());
            // The report is a PageResponse like every other paged endpoint, not a bare array:
            // the frontend reads `content` and walks the pages by this metadata. Asserting the
            // envelope keys here is what stops the shape drifting back to a list.
            assertThat(fields(envelope)).containsExactlyInAnyOrder(
                    "content", "page", "size", "totalElements", "totalPages");
            assertThat(envelope.get("page").asInt()).isEqualTo(page);
            assertThat(envelope.get("totalElements").asLong())
                    .as("totalElements counts the candidates walked, so it is never below "
                            + "the divergences reported on this page")
                    .isGreaterThanOrEqualTo(envelope.get("content").size());
            row = StreamSupport.stream(envelope.get("content").spliterator(), false)
                    .filter(node -> node.get("customerId").asLong() == customerId)
                    .findFirst().orElse(null);
        }
        assertThat(row).as("the seeded divergence is reported on some page").isNotNull();
        assertThat(fields(row)).containsExactlyInAnyOrder(
                "customerId", "cachedPrincipal", "cachedInterest", "cachedPrepaid", "cachedBalance",
                "projectedPrincipal", "projectedInterest", "projectedBalance", "problems");
        assertThat(row.get("problems").get(0).asText()).contains("debt_principal");
        // never repaired
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000007.00");
        jdbc.update("UPDATE customers SET debt_principal = debt_principal - 7 WHERE id = ?",
                customerId);
    }

    // ── DEBT-05 credit check on the sale preview, and D7 on the customer form ──

    @Test
    @DisplayName("POST /sales/preview: creditCheck carries the §G field names")
    void previewCreditCheck() throws Exception {
        Long customerId = customerWithDebt();
        List<Long> f = fertilizer(2);
        String request = "{\"lineItems\":[{\"productId\":" + f.get(0) + ",\"packagingUnitId\":"
                + f.get(1) + ",\"qty\":1}],\"customerId\":" + customerId + ",\"amountPaid\":0}";

        JsonNode preview = body(mvc.perform(postJson("/api/v1/sales/preview", request))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(fields(preview.get("creditCheck"))).containsExactlyInAnyOrder(
                "customerId", "creditLimit", "currentBalance", "afterThisSale", "remainingCredit",
                "exceeded", "overdueAmount", "daysOverdue", "storeCredit", "prepaidApplied");
        assertThat(preview.get("creditCheck").get("currentBalance").asDouble())
                .isEqualTo(1_020_000.00);
    }

    /**
     * Bean-validation failures answer RFC 9457 ProblemDetails
     * ({@code spring.mvc.problemdetails.enabled=true} makes Spring's own advice win over the
     * project's), so a @Valid 400 carries {@code detail}, not a per-field {@code errors} map.
     */
    @Test
    @DisplayName("D7: POST /customers without debtInterestGraceDays → 400, never a silent 30")
    void graceDaysIsRequired() throws Exception {
        mvc.perform(postJson("/api/v1/customers",
                        "{\"fullName\":\"Nguyễn Văn Nợ\",\"phone\":\"" + phone() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid request content."));

        mvc.perform(postJson("/api/v1/customers",
                        "{\"fullName\":\"Nguyễn Văn Nợ\",\"phone\":\"" + phone()
                                + "\",\"debtInterestGraceDays\":0}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.debtInterestGraceDays").value(0));
    }
}
