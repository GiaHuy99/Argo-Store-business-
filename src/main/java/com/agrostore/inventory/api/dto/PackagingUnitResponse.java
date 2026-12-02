package com.agrostore.inventory.api.dto;

import com.agrostore.inventory.persistence.ProductPackagingUnit;

import java.math.BigDecimal;

public record PackagingUnitResponse(
        Long id,
        String unitName,
        BigDecimal conversionFactor,
        boolean isPackage,
        int sealedCount,
        BigDecimal wholePackagePrice,
        BigDecimal partialPrice,
        BigDecimal minSaleQty,
        BigDecimal qtyStep,
        boolean isDefault,
        boolean isActive
) {
    public static PackagingUnitResponse from(ProductPackagingUnit unit) {
        return new PackagingUnitResponse(
                unit.getId(),
                unit.getUnitName(),
                unit.getConversionFactor(),
                unit.isPackage(),
                unit.getSealedCount(),
                unit.getWholePackagePrice(),
                unit.getPartialPrice(),
                unit.getMinSaleQty(),
                unit.getQtyStep(),
                unit.isDefault(),
                unit.isActive()
        );
    }
}
