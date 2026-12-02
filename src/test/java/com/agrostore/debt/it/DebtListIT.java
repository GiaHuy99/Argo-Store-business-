package com.agrostore.debt.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP contract of the store-wide debt list, {@code GET /api/v1/debt}: the page envelope,
 * the exact row key set, the sort whitelist, the balance clamp and the status filter.
 *
 * <p>Every assertion narrows the list with {@code q=<phone>} so a shared database never makes
 * the test depend on other customers.
 */
@AutoConfigureMockMvc
@WithMockUser(roles = {"USER"})
class DebtListIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static Set<String> fields(JsonNode node) {
        return StreamSupport.stream(((Iterable<String>) node::fieldNames).spliterator(), false)
                .collect(Collectors.toSet());
    }

    private String phoneOf(Long customerId) {
        return customerRepository.findById(customerId).orElseThrow().getPhone();
    }

    /** A customer 40 days past due with accrued interest on top. */
    private Long overdueCustomer() {
        Long customerId = customer(0, "2.00", "5000000.00");
        Long debtId = openingBalance(customerId, "1000000.00",
                today().minusDays(40), today().minusDays(40));
        accrue(customerId, debtId, "20000.00", today().minusDays(10));
        return customerId;
    }

    private JsonNode listByPhone(Long customerId, String... params) throws Exception {
        var request = get("/api/v1/debt").param("q", phoneOf(customerId));
        for (int i = 0; i + 1 < params.length; i += 2) {
            request = request.param(params[i], params[i + 1]);
        }
        return body(mvc.perform(request).andExpect(status().isOk()).andReturn());
    }

    @Test
    @DisplayName("GET /debt: PageResponse envelope and the exact row field names")
    void listContract() throws Exception {
        Long customerId = overdueCustomer();

        JsonNode envelope = listByPhone(customerId);
        assertThat(fields(envelope)).containsExactlyInAnyOrder(
                "content", "page", "size", "totalElements", "totalPages");
        assertThat(envelope.get("content")).hasSize(1);

        JsonNode row = envelope.get("content").get(0);
        assertThat(fields(row)).containsExactlyInAnyOrder(
                "customerId", "customerName", "phone", "balance", "principalRemaining",
                "interestRemaining", "storeCredit", "openDebtCount", "oldestDueDate",
                "daysOverdue", "overdueAmount", "lastPaymentOn");
        assertThat(row.get("customerId").asLong()).isEqualTo(customerId);
        assertThat(row.get("balance").decimalValue())
                .isEqualByComparingTo("1020000.00");
        assertThat(row.get("overdueAmount").decimalValue())
                .isEqualByComparingTo("1020000.00");
        assertThat(row.get("openDebtCount").asInt()).isEqualTo(1);
        assertThat(row.get("daysOverdue").asLong()).isEqualTo(40L);
        assertThat(row.get("oldestDueDate").asText())
                .isEqualTo(today().minusDays(40).toString());
        assertThat(row.get("lastPaymentOn").isNull()).isTrue();
    }

    @Test
    @DisplayName("GET /debt?sort=…: only the whitelist is accepted, anything else is a 400")
    void sortWhitelist() throws Exception {
        for (String sort : new String[] {"balance", "daysOverdue", "name", "oldestDueDate"}) {
            mvc.perform(get("/api/v1/debt").param("sort", sort))
                    .andExpect(status().isOk());
        }
        // Unknown text never reaches the query: it is refused before the service is called.
        mvc.perform(get("/api/v1/debt").param("sort", "balance; DROP TABLE customers"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/debt").param("sort", "customerId"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /debt: store credit is never reported as a negative balance (D6)")
    void balanceIsClampedAtZero() throws Exception {
        Long customerId = customer(0, "0.00", "5000000.00");
        storeCredit(customerId, "250000.00");

        JsonNode row = listByPhone(customerId).get("content").get(0);
        assertThat(row.get("balance").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(row.get("storeCredit").decimalValue()).isEqualByComparingTo("250000.00");
        assertThat(row.get("openDebtCount").asInt()).isZero();
        assertThat(row.get("daysOverdue").asLong()).isZero();
    }

    @Test
    @DisplayName("GET /debt?status=OVERDUE keeps the past-due customer and drops the others")
    void overdueFilter() throws Exception {
        Long overdue = overdueCustomer();
        Long credit = customer(0, "0.00", "5000000.00");
        storeCredit(credit, "100000.00");

        assertThat(listByPhone(overdue, "status", "OVERDUE").get("content")).hasSize(1);
        assertThat(listByPhone(credit, "status", "OVERDUE").get("content")).isEmpty();

        assertThat(listByPhone(credit, "status", "WITH_CREDIT").get("content")).hasSize(1);
        assertThat(listByPhone(overdue, "status", "CURRENT").get("content")).isEmpty();
    }
}
