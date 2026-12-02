package com.agrostore.auth.filter;

import com.agrostore.auth.service.ClientIpResolver;
import com.agrostore.auth.service.RateLimitGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Per-principal limiting for authenticated API traffic, replacing the blanket per-IP cap
 * (security review, known issue 2, points 3 and 4). Successor of {@code IpRateLimitFilter}.
 *
 * <p>Two budgets are charged, both keyed on the principal:
 * <ol>
 *   <li>the ordinary API budget, sized for real counter work — a debt customer page is four
 *       calls on first paint, and two clerks sharing one shop IP now have one budget each
 *       instead of fighting over 20 requests a minute;</li>
 *   <li>a much tighter budget on the expensive endpoints ({@code /debt/reconcile}, the debt
 *       statement, {@code /debt/lookup} and the interest-waiver writes), whose cost is set by
 *       the caller, not by the endpoint's shape. Those requests are charged to both.</li>
 * </ol>
 *
 * <p>An <em>anonymous</em> request has no principal to charge, so it falls back to the strict
 * per-IP auth budget keyed on {@link ClientIpResolver} — the same reasoning as a login attempt:
 * unauthenticated traffic is cheap to make and should be cheap to refuse. Every {@code /api/v1}
 * endpoint except the health probe requires authentication anyway, so in practice this only
 * limits probing.
 *
 * <p>Runs <em>after</em> {@code JwtAuthFilter} (which is what populates the
 * {@code SecurityContext}) and therefore after the auth-path filter; see
 * {@code SecurityConfig.filterChain}.
 */
@Component
public class ApiRateLimitFilter extends OncePerRequestFilter {

    private static final String API_PATH_PREFIX = "/api/";
    private static final String ANONYMOUS_PRINCIPAL = "anonymousUser";
    private static final String PRINCIPAL_KEY_PREFIX = "user:";
    private static final String IP_KEY_PREFIX = "ip:";

    private static final Logger log = LoggerFactory.getLogger(ApiRateLimitFilter.class);

    private final RateLimitGuard guard;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;

    public ApiRateLimitFilter(
            RateLimitGuard guard,
            ClientIpResolver clientIpResolver,
            ObjectMapper objectMapper
    ) {
        this.guard = guard;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!guard.isEnabled() || AuthRateLimitFilter.isAuthRequest(request)) {
            return true;
        }
        String path = RateLimitHttp.path(request);
        return path == null || !path.startsWith(API_PATH_PREFIX) || guard.isExempt(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = RateLimitHttp.path(request);
        String principalKey = principalKey(request);
        if (!allow(principalKey)) {
            log.warn("api_rate_limit_exceeded principal={} path={}", principalKey, path);
            RateLimitHttp.writeTooManyRequests(response, objectMapper, guard.retryAfterSeconds());
            return;
        }
        if (guard.isExpensive(path) && !guard.allowExpensive(principalKey)) {
            log.warn("expensive_rate_limit_exceeded principal={} path={}", principalKey, path);
            RateLimitHttp.writeTooManyRequests(response, objectMapper, guard.retryAfterSeconds());
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean allow(String principalKey) {
        return principalKey.startsWith(IP_KEY_PREFIX)
                ? guard.allowAuth(principalKey)
                : guard.allowApi(principalKey);
    }

    /**
     * The budget holder: the authenticated principal when there is one, otherwise the resolved
     * client IP. Prefixed so the two namespaces can never collide (a user named after an IP).
     */
    private String principalKey(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && authentication.getName() != null
                && !authentication.getName().isBlank()
                && !ANONYMOUS_PRINCIPAL.equals(authentication.getName())) {
            return PRINCIPAL_KEY_PREFIX + authentication.getName();
        }
        return IP_KEY_PREFIX + clientIpResolver.resolve(request);
    }
}
