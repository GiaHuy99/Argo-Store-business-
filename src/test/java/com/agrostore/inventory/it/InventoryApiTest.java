package com.agrostore.inventory.it;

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

import java.util.List;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP contract checks: Idempotency-Key handling, status codes, error codes, JSON field names (contracts §F/G). */
@AutoConfigureMockMvc
@WithMockUser
class InventoryApiTest extends InventoryIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private static String saleBody(Long p, Long unit, String qty) {
        return "{\"lineItems\":[{\"productId\":" + p + ",\"packagingUnitId\":" + unit + ",\"qty\":" + qty + "}]}";
    }

    private static MockHttpServletRequestBuilder postJson(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    @DisplayName("POST /sales without Idempotency-Key → 400 IDEMPOTENCY_KEY_MISSING")
    void missingKey() throws Exception {
        List<Long> f = fertilizer(1);
        mvc.perform(postJson("/api/v1/sales", saleBody(f.get(0), f.get(2), "1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_MISSING"));
    }

    @Test
    @DisplayName("POST /sales: 201 then 200 replay with the same body; 422 with a different body; 409 code")
    void createReplayConflict() throws Exception {
        List<Long> f = fertilizer(1);
        String k = key();
        MvcResult first = mvc.perform(postJson("/api/v1/sales", saleBody(f.get(0), f.get(1), "1"))
                        .header("Idempotency-Key", k))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lineItems[0].priceType").value("WHOLE"))
                .andExpect(jsonPath("$.lineItems[0].entryIndex").value(0))
                .andExpect(jsonPath("$.lineItems[0].packEvents[0].eventType").value("TAKEN"))
                .andReturn();
        long id = json.readTree(first.getResponse().getContentAsString()).get("id").asLong();

        mvc.perform(postJson("/api/v1/sales", saleBody(f.get(0), f.get(1), "1")).header("Idempotency-Key", k))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
        mvc.perform(postJson("/api/v1/sales", saleBody(f.get(0), f.get(1), "2")).header("Idempotency-Key", k))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        mvc.perform(postJson("/api/v1/sales", saleBody(f.get(0), f.get(2), "1")).header("Idempotency-Key", key()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"));
        mvc.perform(postJson("/api/v1/sales", saleBody(f.get(0), f.get(2), "0.05")).header("Idempotency-Key", key()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"))
                .andExpect(jsonPath("$.detail").value("BELOW_MIN"));
    }

    @Test
    @DisplayName("AC 45: two parallel POSTs with the same key → one sale, both answered with it")
    void parallelDuplicate() throws Exception {
        List<Long> f = fertilizer(2);
        String k = key();
        String body = saleBody(f.get(0), f.get(2), "5");
        long before = count("sale_transactions");
        Callable<Object> call = () -> mvc.perform(postJson("/api/v1/sales", body).header("Idempotency-Key", k)
                        .with(user("cashier")))
                .andReturn().getResponse();
        List<Object> responses = runConcurrently(call, call);

        List<Integer> statuses = responses.stream()
                .map(r -> ((org.springframework.mock.web.MockHttpServletResponse) r).getStatus()).toList();
        assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        assertThat(count("sale_transactions")).isEqualTo(before + 1);
        assertThat(stock(f.get(0))).isEqualByComparingTo("95000");
    }

    @Test
    @DisplayName("Preview + product + receipt JSON shapes match the contract")
    void jsonShapes() throws Exception {
        List<Long> f = fertilizer(3);
        MvcResult pr = mvc.perform(postJson("/api/v1/sales/preview", saleBody(f.get(0), f.get(1), "2.5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canConfirm").value(true))
                .andExpect(jsonPath("$.entries[0].parts[0].priceType").value("WHOLE"))
                .andExpect(jsonPath("$.entries[0].parts[1].priceType").value("PARTIAL"))
                .andExpect(jsonPath("$.totalAmount").value(2300000.00))
                .andExpect(jsonPath("$.stockAfter[0].breakdown.display").value("25 Kg loose"))
                .andReturn();
        JsonNode entry = json.readTree(pr.getResponse().getContentAsString()).get("entries").get(0);
        assertThat(entry.has("fromLooseAtWholePrice")).isTrue();
        assertThat(entry.get("allocationText").asText()).isEqualTo("Takes 2 sealed Bao 50kg and 25 Kg from the open bag, opens 1 × Bao 50kg");

        mvc.perform(get("/api/v1/products/" + f.get(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saleMode").value("PARTIAL"))
                .andExpect(jsonPath("$.stockBreakdown.display").value("3 × Bao 50kg"))
                .andExpect(jsonPath("$.stockBreakdown.sealed[0].count").value(3))
                .andExpect(jsonPath("$.packagingUnits[0].isPackage").value(true))
                .andExpect(jsonPath("$.packagingUnits[0].wholePackagePrice").value(900000.0))
                .andExpect(jsonPath("$.packagingUnits[0].sealedCount").value(3));

        mvc.perform(get("/api/v1/stock-receipts?productId=" + f.get(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].shrinkageBaseQty").value(3000.0))
                .andExpect(jsonPath("$.content[0].sealedAdded").value(3))
                .andExpect(jsonPath("$.totals.shrinkageCost").value(45600.0));
    }
}
