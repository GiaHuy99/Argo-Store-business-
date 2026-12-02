package com.agrostore.auth.service;

import com.agrostore.auth.config.RateLimitProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.PathMatcher;

import java.util.List;

/**
 * The three request budgets of the application, behind one bean so the filters hold no numbers
 * of their own (security review, known issue 2, points 2–4):
 *
 * <ul>
 *   <li>{@link #allowAuth(String)} — strict, per trusted IP, {@code /api/auth/**} only.</li>
 *   <li>{@link #allowApi(String)} — per principal, ordinary {@code /api/v1/**} traffic. Two
 *       clerks behind one shop router hold two separate budgets, which is the whole point:
 *       the old blanket 20/min/IP locked a two-clerk counter out of its own debt screens.</li>
 *   <li>{@link #allowExpensive(String)} — a tight per-principal budget on the endpoints whose
 *       cost is not bounded by their shape.</li>
 * </ul>
 *
 * <p>Every limit, the window and the path lists come from {@link RateLimitProperties}.
 */
@Component
public class RateLimitGuard {

    private final boolean enabled;
    private final FixedWindowRateLimiter auth;
    private final FixedWindowRateLimiter api;
    private final FixedWindowRateLimiter expensive;
    private final List<String> expensivePaths;
    private final List<String> exemptPaths;
    private final PathMatcher pathMatcher = new AntPathMatcher();

    public RateLimitGuard(RateLimitProperties properties) {
        this.enabled = properties.enabled();
        this.auth = new FixedWindowRateLimiter(properties.authPerMinute(), properties.window());
        this.api = new FixedWindowRateLimiter(properties.authenticatedPerMinute(), properties.window());
        this.expensive = new FixedWindowRateLimiter(properties.expensivePerMinute(), properties.window());
        this.expensivePaths = properties.expensivePaths();
        this.exemptPaths = properties.exemptPaths();
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** @return false when the request must be answered with 429 */
    public boolean allowAuth(String clientIp) {
        return !enabled || auth.allow(clientIp);
    }

    public boolean allowApi(String principalKey) {
        return !enabled || api.allow(principalKey);
    }

    public boolean allowExpensive(String principalKey) {
        return !enabled || expensive.allow(principalKey);
    }

    public boolean isExpensive(String path) {
        return matchesAny(expensivePaths, path);
    }

    public boolean isExempt(String path) {
        return matchesAny(exemptPaths, path);
    }

    /** The {@code Retry-After} to send with a 429; one window, as the counters are fixed-window. */
    public long retryAfterSeconds() {
        return api.retryAfterSeconds();
    }

    private boolean matchesAny(List<String> patterns, String path) {
        if (path == null) {
            return false;
        }
        for (String pattern : patterns) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }
}
