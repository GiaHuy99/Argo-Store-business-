package com.agrostore.inventory.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record SaleLineItemRequest(
        @NotNull Long productId,
        @NotNull Long packagingUnitId,
        @NotNull @DecimalMin("0.001") @Digits(integer = 7, fraction = 3) BigDecimal qty
) {}
