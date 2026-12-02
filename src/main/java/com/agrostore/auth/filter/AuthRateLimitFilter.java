package com.agrostore.auth.filter;

import com.agrostore.auth.service.ClientIpResolver;
import com.agrostore.auth.service.RateLimitGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/**
 * Strict per-IP limiting on {@code /api/auth/**} — login, register, refresh, logout — where
 * brute force is the threat and where a tight budget is therefore worth the risk of annoying an
 * honest client (security review, known issue 2, point 2). Ordinary API traffic is limited
 * per principal instead, by {@link ApiRateLimitFilter}.
 *
 * <p>The IP comes from {@link ClientIpResolver}, so it is the socket address unless an operator
 * has deliberately trusted the peer. Before that fix this filter keyed on a client-supplied
 * header and the brute-force protection it is supposed to provide did not exist.
 *
 * <p>The Resilience4j {@code login} instance still runs on top, unchanged, as a global
 * circuit on the password check.
 */
@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final String AUTH_PATH = "/api/auth";
    private static final Map<String, String> ENDPOINT_LIMITERS = Map.of(
            "/api/auth/login", "login"
    );

    private static final Logger log = LoggerFactory.getLogger(AuthRateLimitFilter.class);

    private final RateLimitGuard guard;
    private final ClientIpResolver clientIpResolver;
    private final RateLimiterRegistry rateLimiterRegistry;
    private final ObjectMapper objectMapper;

    public AuthRateLimitFilter(
            RateLimitGuard guard,
            ClientIpResolver clientIpResolver,
            RateLimiterRegistry rateLimiterRegistry,
            ObjectMapper objectMapper
    ) {
        this.guard = guard;
        this.clientIpResolver = clientIpResolver;
        this.rateLimiterRegistry = rateLimiterRegistry;
        this.objectMapper = objectMapper;
    }

    public static boolean isAuthRequest(HttpServletRequest request) {
        String path = RateLimitHttp.path(request);
        return AUTH_PATH.equals(path) || (path != null && path.startsWith(AUTH_PATH + "/"));
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isAuthRequest(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String clientIp = clientIpResolver.resolve(request);
        if (!guard.allowAuth(clientIp)) {
            log.warn("auth_ip_rate_limit_exceeded clientIp={} path={}", clientIp, RateLimitHttp.path(request));
            RateLimitHttp.writeTooManyRequests(response, objectMapper, guard.retryAfterSeconds());
            return;
        }
        Optional<RateLimiter> endpointLimiter = endpointLimiter(request);
        if (endpointLimiter.isPresent() && !endpointLimiter.get().acquirePermission()) {
            log.warn("auth_endpoint_rate_limit_exceeded clientIp={}", clientIp);
            RateLimitHttp.writeTooManyRequests(response, objectMapper, retryAfterSeconds(endpointLimiter.get()));
            return;
        }
        chain.doFilter(request, response);
    }

    private Optional<RateLimiter> endpointLimiter(HttpServletRequest request) {
        String limiterName = ENDPOINT_LIMITERS.get(RateLimitHttp.path(request));
        if (limiterName == null) {
            return Optional.empty();
        }
        if (rateLimiterRegistry.find(limiterName).isEmpty()
                && rateLimiterRegistry.getConfiguration(limiterName).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(rateLimiterRegistry.rateLimiter(limiterName));
    }

    private static long retryAfterSeconds(RateLimiter rateLimiter) {
        return Math.max(1, rateLimiter.getRateLimiterConfig().getLimitRefreshPeriod().toSeconds());
    }
}
