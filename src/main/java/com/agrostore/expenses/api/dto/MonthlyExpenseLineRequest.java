package com.agrostore.expenses.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * FIN-10: one free-form "other expense" row the owner typed ("Tiền thuê mặt bằng", 4000000).
 *
 * <p>No {@code sortOrder}: the server assigns it from this list's index, so the client cannot
 * send two rows claiming the same position.
 */
public record MonthlyExpenseLineRequest(
        @NotBlank @Size(max = 100) String label,
        @NotNull @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal amount) {
}
