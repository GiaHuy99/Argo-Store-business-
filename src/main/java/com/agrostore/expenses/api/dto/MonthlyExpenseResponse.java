package com.agrostore.expenses.api.dto;

import com.agrostore.expenses.persistence.MonthlyOperatingExpense;

import java.math.BigDecimal;
import java.util.List;

/**
 * FIN-10: one month's expenses as the API returns them.
 *
 * <p>{@code otherExpenses} (Σ lines) and {@code totalExpenses} ({@code electricityCost +
 * otherExpenses}) are computed from the aggregate on every read and never stored — a stored
 * total would be a second source of truth that drifts the first time a line is edited.
 * {@code periodMonth} is the ISO {@code 'YYYY-MM'} string, matching the path variable.
 */
public record MonthlyExpenseResponse(
        String periodMonth,
        BigDecimal electricityCost,
        BigDecimal otherExpenses,
        BigDecimal totalExpenses,
        String note,
        List<MonthlyExpenseLineResponse> lines) {

    public static MonthlyExpenseResponse from(MonthlyOperatingExpense expense) {
        return new MonthlyExpenseResponse(
                expense.getPeriodMonth().toString(),
                expense.getElectricityCost(),
                expense.otherExpenses(),
                expense.totalExpenses(),
                expense.getNote(),
                expense.getLines().stream().map(MonthlyExpenseLineResponse::from).toList());
    }
}
