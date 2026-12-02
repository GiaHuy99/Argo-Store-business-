package com.agrostore.inventory.api.dto;

import com.agrostore.inventory.domain.StockBreakdown;

import java.math.BigDecimal;
import java.util.List;

public record StockBreakdownResponse(
        List<SealedPackResponse> sealed,
        BigDecimal looseQty,
        String looseUnitName,
        BigDecimal looseBaseQty,
        String display
) {
    public static StockBreakdownResponse from(StockBreakdown b) {
        return new StockBreakdownResponse(
                b.sealed().stream().map(p -> new SealedPackResponse(p.unitId(), p.unitName(), p.count())).toList(),
                b.looseQty(), b.looseUnitName(), b.looseBaseQty(), b.display());
    }
}
