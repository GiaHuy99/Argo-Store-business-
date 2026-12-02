package com.agrostore.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Every knob of the request budget, in one place (security review, known issue 2).
 *
 * <p>The old shape was a single Caffeine fixed window of 20 requests/minute keyed on an IP that
 * the client itself could choose through {@code CF-Connecting-IP} / {@code X-Forwarded-For}. That
 * is worthless as a control (rotate the header, get an unlimited budget) and hostile to honest
 * clients (one debt screen is four calls, two clerks share one shop IP). This record replaces it
 * with four budgets:
 *
 * <ul>
 *   <li>{@code authPerMinute} — strict, per <em>trusted</em> IP, on {@code /api/auth/**} only,
 *       where brute force is the threat. Also the budget an <em>anonymous</em> API request gets,
 *       since it has no principal to charge.</li>
 *   <li>{@code authenticatedPerMinute} — per principal, for ordinary {@code /api/v1/**} traffic.
 *       Sized so a busy clerk cannot reach it and two clerks never throttle each other.</li>
 *   <li>{@code expensivePerMinute} — a tight per-principal budget on the handful of endpoints
 *       whose cost is unbounded by shape (reconcile, statement, lookup, interest waivers).</li>
 *   <li>{@code window} — the fixed window all three counters use, and the {@code Retry-After}
 *       the client is told to wait.</li>
 * </ul>
 *
 * <p>{@code trustedProxies} is the precondition for all of it: forwarded headers are honoured
 * only when the immediate peer is in this list, so with the default (empty) the socket address
 * is the only identity that counts and a forged header buys nothing.
 *
 * @param enabled               master switch; false disables both rate-limit filters entirely
 *                              (used by the test suites, never in a deployment)
 * @param trustedProxies        IPs or CIDR blocks whose {@code CF-Connecting-IP} /
 *                              {@code X-Forwarded-For} may be believed. Empty = trust nothing.
 * @param authPerMinute         requests per window per IP on {@code /api/auth/**}
 * @param authenticatedPerMinute requests per window per principal on {@code /api/v1/**}
 * @param expensivePerMinute    requests per window per principal on {@code expensivePaths}
 * @param expensivePaths        Ant patterns charged against the tight budget
 * @param exemptPaths           Ant patterns charged against nothing (health probes)
 * @param window                the fixed window length
 */
@ConfigurationProperties(prefix = "agrostore.rate-limit")
public record RateLimitProperties(
        Boolean enabled,
        List<String> trustedProxies,
        Integer authPerMinute,
        Integer authenticatedPerMinute,
        Integer expensivePerMinute,
        List<String> expensivePaths,
        List<String> exemptPaths,
        Duration window
) {

    private static final int DEFAULT_AUTH_PER_MINUTE = 20;
    private static final int DEFAULT_AUTHENTICATED_PER_MINUTE = 300;
    private static final int DEFAULT_EXPENSIVE_PER_MINUTE = 10;
    private static final Duration DEFAULT_WINDOW = Duration.ofSeconds(60);

    /**
     * The endpoints the security review named: {@code GET /debt/reconcile} (one query per
     * candidate customer), the debt statement (a period the caller chooses),
     * {@code GET /debt/lookup} (a leading-wildcard LIKE) and the interest-waiver writes
     * (a backdated {@code scope=ALL} waiver touches up to 50 customers in one transaction).
     *
     * <p>Also the profit reports (security review 2026-11-27): {@code /summary} issues 7 queries,
     * two of them deliberately WHERE-less all-time scans of {@code customer_debt_ledger} and
     * {@code debt_payments}, and {@code by-product}/{@code by-customer} materialise every row that
     * moved in a window of up to {@code agrostore.reports.max-range-days} days before sorting and
     * paging in Java. Left on the 300/min {@code api} budget these were the cheapest way for an
     * authenticated principal to exhaust a one-box MySQL.
     */
    private static final List<String> DEFAULT_EXPENSIVE_PATHS = List.of(
            "/api/v1/debt/reconcile",
            "/api/v1/debt/lookup",
            "/api/v1/debt/interest-waivers",
            "/api/v1/debt/interest-waivers/*/revoke",
            "/api/v1/customers/*/debt/statement",
            "/api/v1/reports/profit/*"
    );

    private static final List<String> DEFAULT_EXEMPT_PATHS = List.of("/api/v1/health");

    public RateLimitProperties {
        enabled = enabled == null || enabled;
        trustedProxies = trustedProxies == null ? List.of() : List.copyOf(trustedProxies);
        authPerMinute = positiveOr(authPerMinute, DEFAULT_AUTH_PER_MINUTE);
        authenticatedPerMinute = positiveOr(authenticatedPerMinute, DEFAULT_AUTHENTICATED_PER_MINUTE);
        expensivePerMinute = positiveOr(expensivePerMinute, DEFAULT_EXPENSIVE_PER_MINUTE);
        expensivePaths = expensivePaths == null ? DEFAULT_EXPENSIVE_PATHS : List.copyOf(expensivePaths);
        exemptPaths = exemptPaths == null ? DEFAULT_EXEMPT_PATHS : List.copyOf(exemptPaths);
        window = window == null || window.isZero() || window.isNegative() ? DEFAULT_WINDOW : window;
    }

    /** Defaults, for tests and for a context that binds nothing. */
    public static RateLimitProperties defaults() {
        return new RateLimitProperties(null, null, null, null, null, null, null, null);
    }

    private static int positiveOr(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }
}
