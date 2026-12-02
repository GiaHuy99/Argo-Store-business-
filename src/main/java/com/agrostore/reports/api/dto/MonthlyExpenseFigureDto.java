package com.agrostore.reports.api.dto;

import java.math.BigDecimal;

/**
 * FIN-10: one calendar month's operating-expense figures, as the profit summary reports them.
 *
 * <p>The month is a {@code "YYYY-MM"} string rather than a {@code YearMonth} so the wire shape
 * needs no custom serializer and the TypeScript type is a plain {@code string} (contract §E/§G).
 * Only months that actually have an expense record appear in
 * {@link OperatingExpensesDto#months()}.
 *
 * @param periodMonth     the calendar month, {@code "YYYY-MM"}
 * @param electricityCost that month's electricity bill, 2 dp
 * @param otherExpenses   Σ of that month's free-form expense lines, 2 dp
 */
public record MonthlyExpenseFigureDto(
        String periodMonth,
        BigDecimal electricityCost,
        BigDecimal otherExpenses) {
}
