package com.agrostore.inventory.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record StockReceiptRequest(
        @NotNull Long productId,
        @NotNull Long packagingUnitId,
        @NotNull @DecimalMin("0.0001") BigDecimal receivedQty,
        @NotNull @DecimalMin("0") BigDecimal purchasePricePerUnit,
        @Size(max = 500) String notes
) {}
