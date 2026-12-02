package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.WriteOffTarget;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * DEBT-12 (contracts §F): {@code POST /api/v1/customers/{id}/debt/write-off}. The only path
 * that removes money owed without money arriving, so the reason is mandatory — no exceptions.
 */
public record WriteOffRequest(
        @NotNull Long debtId,
        @NotNull WriteOffTarget target,
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotBlank @Size(max = 500) String reason
) {
}
