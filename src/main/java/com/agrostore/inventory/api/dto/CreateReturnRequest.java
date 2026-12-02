package com.agrostore.inventory.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateReturnRequest(
        @NotNull Long originalSaleId,
        @NotNull Long lineItemId,
        @NotNull @DecimalMin("0.001") @Digits(integer = 7, fraction = 3) BigDecimal returnQty,
        @Min(0) Integer sealedPackageCount,
        @Size(max = 500) String reason
) {
    /** Backwards-compatible constructor (no sealed packages). */
    public CreateReturnRequest(Long originalSaleId, Long lineItemId, BigDecimal returnQty, String reason) {
        this(originalSaleId, lineItemId, returnQty, 0, reason);
    }

    public int sealedPackageCountOrZero() {
        return sealedPackageCount == null ? 0 : sealedPackageCount;
    }
}
