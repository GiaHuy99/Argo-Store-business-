package com.agrostore.auth.filter;

import com.agrostore.auth.config.RateLimitProperties;
import com.agrostore.auth.service.ClientIpResolver;
import com.agrostore.auth.service.RateLimitGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code /api/auth/**} keeps a strict per-IP budget — that is where brute force lives — and it
 * is only worth anything now that the IP cannot be chosen by the caller (security review, known
 * issue 2, points 1 and 2). The Resilience4j {@code login} instance is still consulted on top.
 */
class AuthRateLimitFilterTest {

    private static final String LOGIN = "/api/auth/login";
    private static final String ATTACKER_IP = "198.51.100.200";

    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger passedThrough = new AtomicInteger();
    private final FilterChain chain = (request, response) -> passedThrough.incrementAndGet();

    private AuthRateLimitFilter filter(int authPerMinute, List<String> trustedProxies,
                                       RateLimiterRegistry registry) {
        RateLimitProperties properties = new RateLimitProperties(
                true, trustedProxies, authPerMinute, null, null, null, null, null);
        return new AuthRateLimitFilter(new RateLimitGuard(properties),
                new ClientIpResolver(properties), registry, json);
    }

    private static MockHttpServletRequest login(String peer, String forgedHeader) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", LOGIN);
        request.setRequestURI(LOGIN);
        request.setRemoteAddr(peer);
        if (forgedHeader != null) {
            request.addHeader("CF-Connecting-IP", forgedHeader);
            request.addHeader("X-Forwarded-For", forgedHeader);
        }
        return request;
    }

    private int status(AuthRateLimitFilter filter, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response.getStatus();
    }

    @Test
    @DisplayName("SPOOFING FIX: a password-guessing run that rotates CF-Connecting-IP is still cut off")
    void bruteForceCannotRotateItsWayOut() throws Exception {
        AuthRateLimitFilter filter = filter(5, List.of(), RateLimiterRegistry.ofDefaults());

        for (int i = 1; i <= 5; i++) {
            assertThat(status(filter, login(ATTACKER_IP, "203.0.113." + i))).isEqualTo(200);
        }
        assertThat(status(filter, login(ATTACKER_IP, "203.0.113.6"))).isEqualTo(429);
        assertThat(status(filter, login(ATTACKER_IP, null))).isEqualTo(429);
        assertThat(passedThrough.get()).isEqualTo(5);
    }

    @Test
    @DisplayName("the auth budget is strict: tighter than the API budget, and per IP by design")
    void strictPerIpBudget() throws Exception {
        AuthRateLimitFilter filter = filter(2, List.of(), RateLimiterRegistry.ofDefaults());

        assertThat(status(filter, login("203.0.113.1", null))).isEqualTo(200);
        assertThat(status(filter, login("203.0.113.1", null))).isEqualTo(200);
        assertThat(status(filter, login("203.0.113.1", null))).isEqualTo(429);
        // another visitor, own budget
        assertThat(status(filter, login("203.0.113.2", null))).isEqualTo(200);
        assertThat(RateLimitProperties.defaults().authPerMinute())
                .isLessThan(RateLimitProperties.defaults().authenticatedPerMinute());
    }

    @Test
    @DisplayName("behind a trusted proxy the real visitor is limited, not the proxy")
    void trustedProxy() throws Exception {
        AuthRateLimitFilter filter = filter(1, List.of("10.0.0.0/8"), RateLimiterRegistry.ofDefaults());

        assertThat(status(filter, login("10.9.9.9", "203.0.113.1"))).isEqualTo(200);
        assertThat(status(filter, login("10.9.9.9", "203.0.113.2"))).isEqualTo(200);
        assertThat(status(filter, login("10.9.9.9", "203.0.113.1"))).isEqualTo(429);
    }

    @Test
    @DisplayName("the throttled response is a 429 with Retry-After and the project's body")
    void responseShape() throws Exception {
        AuthRateLimitFilter filter = filter(1, List.of(), RateLimiterRegistry.ofDefaults());
        status(filter, login(ATTACKER_IP, null));

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(login(ATTACKER_IP, null), response, chain);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(json.readTree(response.getContentAsString()).get("message").asText())
                .isEqualTo("Rate limit exceeded");
    }

    @Test
    @DisplayName("the Resilience4j login limiter still runs on top of the per-IP budget")
    void resilience4jLoginLimiterStillApplies() throws Exception {
        RateLimiterRegistry registry = RateLimiterRegistry.of(RateLimiterConfig.custom()
                .limitForPeriod(1)
                .limitRefreshPeriod(Duration.ofSeconds(5))
                .timeoutDuration(Duration.ZERO)
                .build());
        registry.rateLimiter("login");
        AuthRateLimitFilter filter = filter(100, List.of(), registry);

        assertThat(status(filter, login("203.0.113.1", null))).isEqualTo(200);
        // A different IP, so the per-IP budget is untouched: the refusal comes from the global
        // login instance, with its own (shorter) Retry-After.
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(login("203.0.113.2", null), response, chain);
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
    }

    @Test
    @DisplayName("a non-auth path is none of this filter's business")
    void nonAuthPathPassesThrough() throws Exception {
        AuthRateLimitFilter filter = filter(1, List.of(), RateLimiterRegistry.ofDefaults());

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/customers/7/debt");
        request.setRequestURI("/api/v1/customers/7/debt");
        request.setRemoteAddr(ATTACKER_IP);
        for (int i = 0; i < 5; i++) {
            assertThat(status(filter, request)).isEqualTo(200);
        }
    }
}
