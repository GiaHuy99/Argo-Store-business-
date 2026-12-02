package com.agrostore.expenses.api.dto;

import com.agrostore.expenses.persistence.MonthlyExpenseLine;

import java.math.BigDecimal;

public record MonthlyExpenseLineResponse(Long id, String label, BigDecimal amount, int sortOrder) {

    public static MonthlyExpenseLineResponse from(MonthlyExpenseLine line) {
        return new MonthlyExpenseLineResponse(line.getId(), line.getLabel(), line.getAmount(),
                line.getSortOrder());
    }
}
