package com.agrostore.inventory.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Required prices (BR-32): package unit → wholePackagePrice; measure unit or PARTIAL product → partialPrice.
 * minSaleQty / qtyStep apply to PARTIAL products only (qtyStep required then; minSaleQty defaults to qtyStep).
 */
public record PackagingUnitRequest(
        @NotBlank @Size(max = 100) String unitName,
        @NotNull @DecimalMin("0.0001") BigDecimal conversionFactor,
        @NotNull Boolean isPackage,
        @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal wholePackagePrice,
        @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal partialPrice,
        @DecimalMin("0.001") @Digits(integer = 7, fraction = 3) BigDecimal minSaleQty,
        @DecimalMin("0.001") @Digits(integer = 7, fraction = 3) BigDecimal qtyStep,
        @NotNull Boolean isDefault
) {}
