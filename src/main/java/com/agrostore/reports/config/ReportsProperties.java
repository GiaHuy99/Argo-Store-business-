package com.agrostore.reports.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * FIN-01…09 read limits. {@code from}/{@code to} are client-controlled on every
 * {@code /api/v1/reports/profit/*} endpoint and every figure is a {@code SUM} over
 * joins, so an unbounded period is an unbounded query (TRD §6.3, same spirit as
 * {@code agrostore.debt.max-statement-days}).
 *
 * <p>Written like {@link com.agrostore.debt.config.DebtLimitsProperties}: a non-positive or
 * missing value falls back to the default instead of disabling the ceiling.
 *
 * @param maxRangeDays        the longest period one profit report may span, both ends inclusive
 * @param revenueAllowanceRate FIN-10 (D-X6): the fraction of {@code accrued.netRevenue} held back
 *                            as the operating allowance, e.g. {@code 0.02} for 2 %. Validated the
 *                            same defensive way {@code maxRangeDays} is: {@code null}, {@code ≤ 0}
 *                            or {@code > 1} falls back to the default and <b>never</b> disables
 *                            the line — a silently missing allowance would overstate every month's
 *                            profit, which is worse than an ignored misconfiguration.
 */
@ConfigurationProperties(prefix = "agrostore.reports")
public record ReportsProperties(Integer maxRangeDays, BigDecimal revenueAllowanceRate) {

    /** TRD §6.3: a leap year, so "the last 12 months" always fits. */
    private static final int DEFAULT_MAX_RANGE_DAYS = 366;

    /** FIN-10 brief §4: 2 %. */
    private static final BigDecimal DEFAULT_REVENUE_ALLOWANCE_RATE = new BigDecimal("0.02");

    public ReportsProperties {
        maxRangeDays = maxRangeDays == null || maxRangeDays <= 0
                ? DEFAULT_MAX_RANGE_DAYS
                : maxRangeDays;
        revenueAllowanceRate = revenueAllowanceRate == null
                || revenueAllowanceRate.signum() <= 0
                || revenueAllowanceRate.compareTo(BigDecimal.ONE) > 0
                ? DEFAULT_REVENUE_ALLOWANCE_RATE
                : revenueAllowanceRate;
    }
}
