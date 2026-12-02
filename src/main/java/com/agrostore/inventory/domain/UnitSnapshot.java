package com.agrostore.inventory.domain;

import java.math.BigDecimal;

/** Immutable view of one active packaging unit, built from locked entities by the service layer. */
public record UnitSnapshot(Long unitId, String unitName, BigDecimal factor, boolean isPackage,
                           int sealedCount, BigDecimal wholePackagePrice, BigDecimal partialPrice,
                           BigDecimal minSaleQty, BigDecimal qtyStep) {

    public UnitSnapshot withSealedCount(int newCount) {
        return new UnitSnapshot(unitId, unitName, factor, isPackage, newCount,
                wholePackagePrice, partialPrice, minSaleQty, qtyStep);
    }
}
