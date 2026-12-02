package com.agrostore.reports.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * FIN-10: the operating-expense block of {@code GET /api/v1/reports/profit/summary} — the costs
 * that are real but have no row in a sale: the electricity bill, the owner's own free-form
 * expense lines, and the allowance held back against revenue (contract §E, D-X4).
 *
 * <p>{@code revenueAllowanceLoss} is <b>not</b> {@code losses.shrinkageCost}. The allowance is a
 * percentage of {@code accrued.netRevenue} held back for the ordinary slippage of running the
 * shop; shrinkage is the weighing loss actually booked on stock receipts. They are two different
 * lines with two different labels and must never be merged (D-X7).
 *
 * <p>Monthly bills are never pro-rated by days: a report covering part of a month counts that
 * month's expenses whole, which is exactly what {@code monthsCovered}, {@code singleMonth} and
 * {@code coversWholeMonths} let the dashboard state in words (D-X8).
 *
 * @param electricityCost      Σ electricity over every calendar month the period touches, 2 dp
 * @param otherExpenses        Σ of every free-form expense line over those months, 2 dp
 * @param revenueAllowanceLoss {@code round(accrued.netRevenue × rate, 2)}; {@code 0.00} and never
 *                             {@code null} when there is no revenue — only {@code marginPercent}
 *                             is nullable in this module
 * @param allowanceRatePercent the configured rate ×100 (e.g. {@code 2.00}), so the UI can label
 *                             the line without knowing the rate
 * @param monthsCovered        how many calendar months the report period touches — computed from
 *                             the period itself, so a month with no expense record still counts
 * @param singleMonth          whether the period touches exactly one calendar month. Named
 *                             {@code singleMonth}, not {@code isSingleMonth}: a record component
 *                             called {@code isSingleMonth} would serialise under that same name
 *                             (contract §E).
 * @param coversWholeMonths    whether the period starts on the first day of its first month and
 *                             ends on the last day of its last month
 * @param months               the per-month figures, ascending; only months that have a record
 */
public record OperatingExpensesDto(
        BigDecimal electricityCost,
        BigDecimal otherExpenses,
        BigDecimal revenueAllowanceLoss,
        BigDecimal allowanceRatePercent,
        int monthsCovered,
        boolean singleMonth,
        boolean coversWholeMonths,
        List<MonthlyExpenseFigureDto> months) {

    public OperatingExpensesDto {
        months = months == null ? List.of() : List.copyOf(months);
    }
}
