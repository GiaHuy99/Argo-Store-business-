package com.agrostore.debt.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The reshaped rate limiting, through the real filter chain (security review, known issue 2,
 * point 5: "add one IT that asserts the limit *does* fire — today nothing tests it").
 *
 * <p>Every other suite runs with {@code agrostore.rate-limit.enabled=false}, set once for the
 * whole test JVM in {@code pom.xml}; that single switch replaced the five scattered
 * {@code @MockitoBean IpRateLimiter} overrides. This class re-enables the limiters with tiny
 * budgets (inlined {@code @TestPropertySource} values outrank system properties) and is the
 * only place that asserts them end to end.
 *
 * <p>The budgets are shared by every test in the class (one window, one application context),
 * so each test uses its own principal and its own peer address.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "agrostore.rate-limit.enabled=true",
        "agrostore.rate-limit.trusted-proxies=",
        "agrostore.rate-limit.auth-per-minute=2",
        "agrostore.rate-limit.authenticated-per-minute=3",
        "agrostore.rate-limit.expensive-per-minute=1",
        "agrostore.rate-limit.window=60s"
})
class RateLimitIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;

    private static MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder builder, String peer) {
        return builder.with(request -> {
            request.setRemoteAddr(peer);
            return request;
        });
    }

    private Long customerWithDebt() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", LocalDate.now().minusDays(40),
                LocalDate.now().minusDays(40));
        return customerId;
    }

    @Test
    @DisplayName("per principal: a clerk spends their own budget and a second clerk on the same IP is unaffected")
    void twoClerksOneShopIp() throws Exception {
        Long customerId = customerWithDebt();
        String url = "/api/v1/customers/" + customerId + "/debt";

        for (int i = 0; i < 3; i++) {
            mvc.perform(from(get(url).with(user("clerk-a").roles("USER")), "203.0.113.20"))
                    .andExpect(status().isOk());
        }
        mvc.perform(from(get(url).with(user("clerk-a").roles("USER")), "203.0.113.20"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"));

        // Same shop router, different clerk: untouched budget — the old per-IP cap locked them
        // out of each other's screens.
        mvc.perform(from(get(url).with(user("clerk-b").roles("USER")), "203.0.113.20"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("the expensive-endpoint budget fires long before the ordinary one")
    void expensiveEndpointBudget() throws Exception {
        Long customerId = customerWithDebt();
        String statement = "/api/v1/customers/" + customerId + "/debt/statement";

        mvc.perform(from(get(statement).with(user("clerk-c").roles("USER")), "203.0.113.21"))
                .andExpect(status().isOk());
        mvc.perform(from(get(statement).with(user("clerk-c").roles("USER")), "203.0.113.21"))
                .andExpect(status().isTooManyRequests());

        // The ordinary debt summary is still served: only the expensive budget is spent.
        mvc.perform(from(get("/api/v1/customers/" + customerId + "/debt")
                        .with(user("clerk-c").roles("USER")), "203.0.113.21"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("spoofing fix: an anonymous caller rotating X-Forwarded-For is throttled per socket address")
    void forgedForwardedHeaderGetsNoFreshBudget() throws Exception {
        // A cheap endpoint on purpose: this test is about the IP budget, not the expensive one.
        String url = "/api/v1/customers/1/debt";

        // Unauthenticated, so it is charged per IP; 401 proves the request reached authorization.
        mvc.perform(from(get(url).header("X-Forwarded-For", "198.51.100.1"), "203.0.113.22"))
                .andExpect(status().isUnauthorized());
        mvc.perform(from(get(url).header("X-Forwarded-For", "198.51.100.2"), "203.0.113.22"))
                .andExpect(status().isUnauthorized());
        // Third request, third invented client address, same peer: refused.
        mvc.perform(from(get(url).header("CF-Connecting-IP", "198.51.100.3"), "203.0.113.22"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("the health probe is never throttled")
    void healthIsExempt() throws Exception {
        for (int i = 0; i < 6; i++) {
            mvc.perform(from(get("/api/v1/health"), "203.0.113.23")).andExpect(status().isOk());
        }
    }
}
