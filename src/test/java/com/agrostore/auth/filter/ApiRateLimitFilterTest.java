package com.agrostore.auth.filter;

import com.agrostore.auth.config.RateLimitProperties;
import com.agrostore.auth.service.ClientIpResolver;
import com.agrostore.auth.service.RateLimitGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The reshaped API budget (security review, known issue 2, points 1, 3 and 4):
 * per principal rather than per IP, with a tight second budget on the expensive endpoints, and
 * no way for a forged forwarded header to mint a fresh budget.
 */
class ApiRateLimitFilterTest {

    private static final String SHOP_IP = "203.0.113.9";
    private static final String STATEMENT = "/api/v1/customers/7/debt/statement";
    private static final String SUMMARY = "/api/v1/customers/7/debt";

    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger passedThrough = new AtomicInteger();
    private final FilterChain chain = (request, response) -> passedThrough.incrementAndGet();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private ApiRateLimitFilter filter(RateLimitProperties properties) {
        return new ApiRateLimitFilter(
                new RateLimitGuard(properties), new ClientIpResolver(properties), json);
    }

    private static RateLimitProperties properties(Integer auth, Integer api, Integer expensive,
                                                  List<String> trustedProxies) {
        return new RateLimitProperties(true, trustedProxies, auth, api, expensive, null, null, null);
    }

    private static MockHttpServletRequest request(String path, String peer, String forgedHeader) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        request.setRemoteAddr(peer);
        if (forgedHeader != null) {
            request.addHeader("X-Forwarded-For", forgedHeader);
            request.addHeader("CF-Connecting-IP", forgedHeader);
        }
        return request;
    }

    private static void authenticateAs(String username) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                username, "n/a", AuthorityUtils.createAuthorityList("ROLE_USER")));
    }

    private int status(ApiRateLimitFilter filter, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response.getStatus();
    }

    @Test
    @DisplayName("SPOOFING FIX: rotating a forged X-Forwarded-For / CF-Connecting-IP buys no extra budget")
    void forgedForwardedHeaderGetsNoFreshBudget() throws Exception {
        ApiRateLimitFilter filter = filter(properties(3, 3, 3, List.of()));

        for (int i = 1; i <= 3; i++) {
            assertThat(status(filter, request(SUMMARY, SHOP_IP, "198.51.100." + i))).isEqualTo(200);
        }
        // Fourth request, fourth invented client address, same real peer — refused.
        assertThat(status(filter, request(SUMMARY, SHOP_IP, "198.51.100.4"))).isEqualTo(429);
        assertThat(passedThrough.get()).isEqualTo(3);

        // Control: a genuinely different peer does get its own budget.
        assertThat(status(filter, request(SUMMARY, "203.0.113.10", "198.51.100.4"))).isEqualTo(200);
    }

    @Test
    @DisplayName("a trusted proxy's forwarded header is honoured, so a real deployment still sees real clients")
    void trustedProxyHeaderIsHonoured() throws Exception {
        ApiRateLimitFilter filter = filter(properties(1, 1, 1, List.of("10.0.0.0/8")));

        assertThat(status(filter, request(SUMMARY, "10.1.2.3", "198.51.100.1"))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, "10.1.2.3", "198.51.100.2"))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, "10.1.2.3", "198.51.100.1"))).isEqualTo(429);
    }

    @Test
    @DisplayName("PER-PRINCIPAL: two clerks behind one shop IP do not throttle each other")
    void twoPrincipalsOneIp() throws Exception {
        ApiRateLimitFilter filter = filter(properties(100, 2, 100, List.of()));

        authenticateAs("clerk-a");
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(429);

        // Same shop router, same socket address, a second clerk: untouched budget.
        authenticateAs("clerk-b");
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(429);

        // …and clerk-a is still refused, i.e. the budgets really are separate counters.
        authenticateAs("clerk-a");
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(429);
    }

    @Test
    @DisplayName("a clerk's own forged header cannot reset their principal budget either")
    void principalBudgetIgnoresHeaders() throws Exception {
        ApiRateLimitFilter filter = filter(properties(100, 1, 100, List.of()));
        authenticateAs("clerk-a");

        assertThat(status(filter, request(SUMMARY, SHOP_IP, "198.51.100.1"))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, "198.51.100.77", "198.51.100.2"))).isEqualTo(429);
    }

    @Test
    @DisplayName("EXPENSIVE ENDPOINTS: the tight budget fires while ordinary traffic continues")
    void expensiveBudget() throws Exception {
        ApiRateLimitFilter filter = filter(properties(100, 50, 1, List.of()));
        authenticateAs("clerk-a");

        assertThat(status(filter, request(STATEMENT, SHOP_IP, null))).isEqualTo(200);
        assertThat(status(filter, request("/api/v1/debt/reconcile", SHOP_IP, null))).isEqualTo(429);

        // The debt summary is not expensive, so the clerk can keep working.
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(200);
        // …and a second clerk has their own expensive budget.
        authenticateAs("clerk-b");
        assertThat(status(filter, request(STATEMENT, SHOP_IP, null))).isEqualTo(200);
    }

    @Test
    @DisplayName("a throttled request answers 429 with Retry-After and the project's error body")
    void responseShape() throws Exception {
        ApiRateLimitFilter filter = filter(properties(1, 1, 1, List.of()));
        authenticateAs("clerk-a");
        status(filter, request(SUMMARY, SHOP_IP, null));

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request(SUMMARY, SHOP_IP, null), response, chain);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(response.getContentType()).isEqualTo("application/json");
        var body = json.readTree(response.getContentAsString());
        assertThat(body.get("status").asInt()).isEqualTo(429);
        assertThat(body.get("error").asText()).isEqualTo("Too Many Requests");
        assertThat(body.get("message").asText()).isEqualTo("Rate limit exceeded");
        assertThat(body.has("timestamp")).isTrue();
    }

    @Test
    @DisplayName("the auth paths, the health probe and non-API paths are left to their own filters")
    void pathsThisFilterDoesNotTouch() throws Exception {
        ApiRateLimitFilter filter = filter(properties(1, 1, 1, List.of()));

        for (String path : List.of("/api/auth/login", "/api/v1/health", "/actuator/info")) {
            for (int i = 0; i < 5; i++) {
                assertThat(status(filter, request(path, SHOP_IP, null)))
                        .as(path)
                        .isEqualTo(200);
            }
        }
    }

    @Test
    @DisplayName("an anonymous token is charged per IP, not treated as a principal")
    void anonymousTokenIsChargedPerIp() throws Exception {
        ApiRateLimitFilter filter = filter(properties(1, 100, 100, List.of()));
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(200);
        assertThat(status(filter, request(SUMMARY, SHOP_IP, null))).isEqualTo(429);
    }

    @Test
    @DisplayName("disabled by configuration means the filter never refuses anything")
    void disabled() throws Exception {
        ApiRateLimitFilter filter = filter(new RateLimitProperties(
                false, List.of(), 1, 1, 1, null, null, null));
        authenticateAs("clerk-a");

        for (int i = 0; i < 10; i++) {
            assertThat(status(filter, request(STATEMENT, SHOP_IP, null))).isEqualTo(200);
        }
    }
}
