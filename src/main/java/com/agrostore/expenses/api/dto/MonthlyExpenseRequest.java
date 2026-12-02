package com.agrostore.expenses.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * FIN-10 upsert body for one calendar month. The month itself is the path variable, not a
 * field, so the body cannot disagree with the URL.
 *
 * @param lines zero or more other-expense rows; {@code null} is treated as "no other
 *              expenses", which is a legitimate month (electricity only)
 */
public record MonthlyExpenseRequest(
        @NotNull @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal electricityCost,
        @Size(max = 500) String note,
        @Valid List<@NotNull MonthlyExpenseLineRequest> lines) {

    /** Never null, so the service and the aggregate never branch on it. */
    public List<MonthlyExpenseLineRequest> linesOrEmpty() {
        return lines == null ? List.of() : lines;
    }
}
