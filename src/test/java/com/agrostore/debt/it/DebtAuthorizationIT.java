package com.agrostore.debt.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CRITICAL-S1 and LOW-S14 (security review): the money endpoints were all
 * {@code isAuthenticated()}, and nothing in the suite asserted that a non-privileged principal
 * is <em>refused</em> — which is why it shipped. One negative test per privileged endpoint,
 * plus the positive counterpart, so a later refactor cannot quietly remove the matrix.
 *
 * <p>The matrix under test (security review CRITICAL-S1):
 * <ul>
 *   <li>write-off (DEBT-12), {@code scope=ALL} waiver, {@code GET /debt/reconcile} → ADMIN</li>
 *   <li>reversal (DEBT-07), opening balance (DEBT-09), scoped waivers (DEBT-13) → ADMIN or MANAGER</li>
 *   <li>recording a payment (DEBT-03) and every debt {@code GET} → any authenticated clerk</li>
 * </ul>
 */
@AutoConfigureMockMvc
class DebtAuthorizationIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Idempotency-Key", key());
    }

    private Long customerWithDebt() {
        Long customerId = customer(0, "2.00", "5000000.00");
        openingBalance(customerId, "1000000.00", LocalDate.now().minusDays(40),
                LocalDate.now().minusDays(40));
        return customerId;
    }

    // ── ADMIN only ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("DEBT-12 write-off: a clerk is refused, the owner is not")
    void writeOffIsOwnerOnly() throws Exception {
        Long customerId = customerWithDebt();
        Long debtId = debtRepository.findByCustomerIdOrderByIdAsc(customerId).getFirst().getId();
        String body = "{\"debtId\":" + debtId + ",\"target\":\"PRINCIPAL\",\"amount\":1000.00,"
                + "\"reason\":\"test\"}";

        mvc.perform(json("/api/v1/customers/" + customerId + "/debt/write-off", body)
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(json("/api/v1/customers/" + customerId + "/debt/write-off", body)
                        .with(user("manager").roles("MANAGER")))
                .andExpect(status().isForbidden());
        mvc.perform(json("/api/v1/customers/" + customerId + "/debt/write-off", body)
                        .with(user("owner").roles("ADMIN")))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("GET /debt/reconcile: a clerk is refused, the owner is not")
    void reconcileIsOwnerOnly() throws Exception {
        mvc.perform(get("/api/v1/debt/reconcile").with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/debt/reconcile").with(user("manager").roles("MANAGER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/debt/reconcile").with(user("owner").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("DEBT-13 scope=ALL: a manager may waive one customer but not the whole book")
    void allScopeWaiverIsOwnerOnly() throws Exception {
        Long customerId = customerWithDebt();
        LocalDate today = LocalDate.now();
        String all = "{\"scope\":\"ALL\",\"fromDate\":\"" + today + "\",\"toDate\":\""
                + today.plusDays(30) + "\",\"reason\":\"mất mùa\",\"confirmAll\":true}";
        String one = "{\"scope\":\"CUSTOMER\",\"customerId\":" + customerId + ",\"fromDate\":\""
                + today + "\",\"toDate\":\"" + today.plusDays(30) + "\",\"reason\":\"mất mùa\"}";

        mvc.perform(json("/api/v1/debt/interest-waivers", all)
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        // A manager passes the method-level rule and is then refused by the service, which is
        // the last trusted decision point for a body-dependent rule.
        mvc.perform(json("/api/v1/debt/interest-waivers", all)
                        .with(user("manager").roles("MANAGER")))
                .andExpect(status().isForbidden());
        mvc.perform(json("/api/v1/debt/interest-waivers", one)
                        .with(user("manager").roles("MANAGER")))
                .andExpect(status().isCreated());
    }

    // ── ADMIN or MANAGER ──────────────────────────────────────────────────────

    @Test
    @DisplayName("DEBT-07 reversal: a clerk may take a payment but not un-do one")
    void reversalIsManagerOrOwner() throws Exception {
        Long customerId = customerWithDebt();
        String payment = "{\"customerId\":" + customerId + ",\"amount\":100000.00}";

        // A clerk must be able to take money (DEBT-03).
        mvc.perform(json("/api/v1/debt-payments", payment).with(user("clerk").roles("USER")))
                .andExpect(status().isCreated());
        Long paymentId = paymentRepository
                .findFirstByCustomerIdOrderByPaidOnDescIdDesc(customerId).orElseThrow().getId();
        String reason = "{\"reason\":\"thu nhầm\"}";

        mvc.perform(json("/api/v1/debt-payments/" + paymentId + "/reverse", reason)
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(json("/api/v1/debt-payments/" + paymentId + "/reverse", reason)
                        .with(user("manager").roles("MANAGER")))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("DEBT-09 opening balance: a clerk may not invent debt the system has no document for")
    void openingBalanceIsManagerOrOwner() throws Exception {
        Long customerId = customer(0, "2.00");
        String body = "{\"amount\":250000.00,\"openedOn\":\"" + LocalDate.now().minusDays(5)
                + "\",\"note\":\"nợ cũ\"}";

        mvc.perform(json("/api/v1/customers/" + customerId + "/debt/opening-balance", body)
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(json("/api/v1/customers/" + customerId + "/debt/opening-balance", body)
                        .with(user("manager").roles("MANAGER")))
                .andExpect(status().isCreated());
    }

    // ── Every authenticated clerk ─────────────────────────────────────────────

    @Test
    @DisplayName("the read side stays open to any authenticated clerk — a counter has to see a balance")
    void theReadSideIsOpenToClerks() throws Exception {
        Long customerId = customerWithDebt();

        mvc.perform(get("/api/v1/customers/" + customerId + "/debt")
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/customers/" + customerId + "/debts")
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/customers/" + customerId + "/debt/ledger")
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/customers/" + customerId + "/debt/statement")
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/debt/overdue").with(user("clerk").roles("USER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/debt/lookup").param("q", "IT")
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isOk());
    }
}
