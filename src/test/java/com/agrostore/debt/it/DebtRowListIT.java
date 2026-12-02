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

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP contract of the store-wide per-debt list, {@code GET /api/v1/debt/debts}: the page
 * envelope, the exact row key set, the "settled rows are included by default" rule, the status
 * and customer filters and the sort whitelist.
 *
 * <p>Every assertion narrows the list with {@code customerId} so a shared database never makes
 * the test depend on other customers.
 */
@AutoConfigureMockMvc
@WithMockUser(roles = {"USER"})
class DebtRowListIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static Set<String> fields(JsonNode node) {
        return StreamSupport.stream(((Iterable<String>) node::fieldNames).spliterator(), false)
                .collect(Collectors.toSet());
    }

    private JsonNode rowsOf(Long customerId, String... params) throws Exception {
        var request = get("/api/v1/debt/debts").param("customerId", String.valueOf(customerId));
        for (int i = 0; i + 1 < params.length; i += 2) {
            request = request.param(params[i], params[i + 1]);
        }
        return body(mvc.perform(request).andExpect(status().isOk()).andReturn());
    }

    private static List<String> statuses(JsonNode envelope) {
        return StreamSupport.stream(envelope.get("content").spliterator(), false)
                .map(row -> row.get("status").asText()).toList();
    }

    @Test
    @DisplayName("GET /debt/debts: PageResponse envelope and the exact row field names")
    void rowContract() throws Exception {
        Long customerId = customer(0, "2.00", "5000000.00");
        Long debtId = openingBalance(customerId, "1000000.00",
                today().minusDays(40), today().minusDays(40));
        accrue(customerId, debtId, "20000.00", today().minusDays(10));

        JsonNode envelope = rowsOf(customerId);
        assertThat(fields(envelope)).containsExactlyInAnyOrder(
                "content", "page", "size", "totalElements", "totalPages");
        assertThat(envelope.get("content")).hasSize(1);

        JsonNode row = envelope.get("content").get(0);
        assertThat(fields(row)).containsExactlyInAnyOrder(
                "debtId", "customerId", "customerName", "phone", "status", "originType",
                "originSaleId", "originalAmount", "principalRemaining", "interestRemaining",
                "balance", "openedOn", "dueDate", "graceDaysGranted", "daysOverdue",
                "lastAccruedThrough");
        assertThat(row.get("debtId").asLong()).isEqualTo(debtId);
        assertThat(row.get("customerId").asLong()).isEqualTo(customerId);
        assertThat(row.get("status").asText()).isEqualTo("OPEN");
        assertThat(row.get("originType").asText()).isEqualTo("OPENING_BALANCE");
        assertThat(row.get("originSaleId").isNull()).isTrue();
        assertThat(row.get("originalAmount").decimalValue()).isEqualByComparingTo("1000000.00");
        assertThat(row.get("balance").decimalValue()).isEqualByComparingTo("1020000.00");
        assertThat(row.get("daysOverdue").asLong()).isEqualTo(40L);
        assertThat(row.get("dueDate").asText()).isEqualTo(today().minusDays(40).toString());
        assertThat(row.get("lastAccruedThrough").asText())
                .isEqualTo(today().minusDays(10).toString());
    }

    @Test
    @DisplayName("settled debts are listed by default and excluded by status=OPEN")
    void settledRowsAreIncludedByDefault() throws Exception {
        Long customerId = customer(0, "0.00", "5000000.00");
        openingBalance(customerId, "100000.00", today().minusDays(5), today().plusDays(30));
        pay(customerId, "100000.00", false);
        Long openDebtId = openingBalance(customerId, "50000.00",
                today(), today().plusDays(30));

        assertThat(statuses(rowsOf(customerId)))
                .containsExactlyInAnyOrder("SETTLED", "OPEN");

        JsonNode openOnly = rowsOf(customerId, "status", "OPEN");
        assertThat(statuses(openOnly)).containsExactly("OPEN");
        assertThat(openOnly.get("content").get(0).get("debtId").asLong()).isEqualTo(openDebtId);
        assertThat(openOnly.get("totalElements").asLong()).isEqualTo(1L);

        JsonNode settledOnly = rowsOf(customerId, "status", "SETTLED");
        assertThat(statuses(settledOnly)).containsExactly("SETTLED");
        assertThat(settledOnly.get("content").get(0).get("daysOverdue").asLong()).isZero();
    }

    @Test
    @DisplayName("customerId scopes the list to one customer")
    void customerIdScoping() throws Exception {
        Long mine = customer(0, "0.00", "5000000.00");
        Long other = customer(0, "0.00", "5000000.00");
        openingBalance(mine, "10000.00", today(), today().plusDays(30));
        openingBalance(other, "20000.00", today(), today().plusDays(30));

        JsonNode envelope = rowsOf(mine);
        assertThat(envelope.get("totalElements").asLong()).isEqualTo(1L);
        assertThat(envelope.get("content").get(0).get("customerId").asLong()).isEqualTo(mine);

        JsonNode everyone = body(mvc.perform(get("/api/v1/debt/debts").param("size", "100"))
                .andExpect(status().isOk()).andReturn());
        assertThat(everyone.get("totalElements").asLong()).isGreaterThanOrEqualTo(2L);
    }

    @Test
    @DisplayName("the sort and status whitelists answer 400, every accepted token answers 200")
    void sortAndStatusWhitelist() throws Exception {
        for (String sort : List.of("dueDate", "balance", "openedOn", "customerName")) {
            mvc.perform(get("/api/v1/debt/debts").param("sort", sort))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/v1/debt/debts").param("sort", "dueDate; DROP TABLE customer_debts"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/debt/debts").param("sort", "debtId"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/debt/debts").param("status", "PENDING"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/debt/debts").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/debt/debts").param("size", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/debt/debts").param("size", "101"))
                .andExpect(status().isBadRequest());
    }
}
