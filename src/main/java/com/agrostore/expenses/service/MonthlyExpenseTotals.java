package com.agrostore.expenses.service;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/**
 * FIN-10: what {@code reports} is allowed to know about operating expenses — a pure record,
 * so no JPA entity, lazy collection or transaction boundary crosses the package line (D-X1).
 *
 * <p>Only months that actually have a record appear in {@link #months()}; a range with no
 * records yields zeros and an empty list, never {@code null}. Months are <b>not</b> pro-rated
 * by days: a monthly bill belongs to its month, so a report covering part of a month still
 * counts that month whole, and {@code monthsWithData} lets the dashboard say so (D-X8).
 *
 * @param electricityCost Σ over the months in range, 2 dp
 * @param otherExpenses   Σ of every free-form line over the months in range, 2 dp
 * @param monthsWithData  how many calendar months in range have a record
 */
public record MonthlyExpenseTotals(
        BigDecimal electricityCost,
        BigDecimal otherExpenses,
        int monthsWithData,
        List<MonthlyExpenseFigure> months) {

    public MonthlyExpenseTotals {
        months = months == null ? List.of() : List.copyOf(months);
    }

    /** One month's two figures. */
    public record MonthlyExpenseFigure(YearMonth month, BigDecimal electricityCost,
                                       BigDecimal otherExpenses) {
    }
}
