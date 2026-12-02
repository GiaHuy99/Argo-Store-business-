package com.agrostore.expenses.service;

import java.time.YearMonth;

/**
 * FIN-10 read-only port — the <b>only</b> thing {@code com.agrostore.reports} may call in this
 * domain (D-X1/D-X3).
 *
 * <p>It exists so the profit report can subtract operating expenses without {@code reports}
 * gaining a write path, a repository, a migration or a table of its own: the published profit
 * contract states that {@code reports} writes nothing. Nothing JPA-shaped crosses this
 * boundary — see {@link MonthlyExpenseTotals}.
 */
public interface IMonthlyExpenseQueryService {

    /**
     * Totals over every calendar month the range touches, inclusive, whole months only.
     *
     * <p>A range with no records returns zeros and an empty month list, never {@code null}, so
     * the caller never branches on absence.
     */
    MonthlyExpenseTotals totalsFor(YearMonth firstMonth, YearMonth lastMonth);
}
