package com.agrostore.reports.api.dto;

import java.math.BigDecimal;

/**
 * The accrued column of TRD §6.3 — profit recognised when the goods left the store, whether or
 * not the customer has paid. Field names are the API contract; do not rename them.
 *
 * @param netRevenue       {@code grossRevenue − refunds}
 * @param netCogs          {@code grossCogs − cogsReversed}; shrinkage is <em>not</em> in here (FIN-06)
 * @param salesProfit      {@code netRevenue − netCogs}
 * @param netProfit        {@code salesProfit + interestCollected} — losses are deliberately not
 *                         subtracted here (D-F6), they are in {@code losses} and
 *                         {@code netProfitAfterLosses}
 * @param marginPercent    {@code netProfit / netRevenue × 100}, or {@code null} when there is no
 *                         revenue — never {@code 0}
 */
public record AccruedProfitDto(
        BigDecimal grossRevenue,
        BigDecimal refunds,
        BigDecimal netRevenue,
        BigDecimal grossCogs,
        BigDecimal cogsReversed,
        BigDecimal netCogs,
        BigDecimal salesProfit,
        BigDecimal interestCollected,
        BigDecimal netProfit,
        BigDecimal marginPercent) {
}
