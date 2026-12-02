package com.agrostore.reports.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * {@code GET /api/v1/reports/profit/summary} — the exact shape of TRD §6.3.
 *
 * <p>{@code from}/{@code to} are echoed back because both are optional on the request: the
 * caller must be able to see which period was actually reported (D-F4).
 *
 * @param realized             the cash-realized column (FIN-04, D-F5): what the money
 *                             actually collected in the period paid for
 * @param netProfitAfterLosses {@code accrued.netProfit − losses.shrinkageCost −
 *                             losses.principalWrittenOff}. Refunds are not subtracted again —
 *                             they are already out of {@code netRevenue}.
 * @param operating            FIN-10: the operating-expense block — electricity, the owner's own
 *                             expense lines and the revenue allowance. Appended at the end of this
 *                             record; every component above keeps its name, position, type and
 *                             value (contract §E).
 * @param netProfitForMonth    FIN-10 bottom line, contract §F: {@code accrued.netRevenue −
 *                             accrued.netCogs − operating.otherExpenses −
 *                             operating.revenueAllowanceLoss − operating.electricityCost}. It
 *                             starts from {@code accrued.salesProfit} and therefore excludes
 *                             collected interest, weighing shrinkage and written-off principal —
 *                             it is <b>not</b> {@code netProfitAfterLosses} minus expenses. May be
 *                             negative, and a negative value means a loss, not zero.
 */
public record ProfitSummaryResponse(
        LocalDate from,
        LocalDate to,
        AccruedProfitDto accrued,
        RealizedProfitDto realized,
        InterestFiguresDto interest,
        LossFiguresDto losses,
        BigDecimal netProfitAfterLosses,
        OperatingExpensesDto operating,
        BigDecimal netProfitForMonth) {
}
