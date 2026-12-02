package com.agrostore.inventory.domain;

import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Immutable stock state of one product: the single stock balance plus the sealed
 * package counts of its active units. Loose stock is derived, never stored (D2).
 */
public record StockSnapshot(Long productId, String productName, BaseUnit baseUnit, SaleMode saleMode,
                            BigDecimal stockBaseQty, List<UnitSnapshot> units) {

    public StockSnapshot {
        units = List.copyOf(units);
    }

    /** Base quantity held in sealed packages. */
    public BigDecimal sealedBaseQty() {
        return units.stream()
                .filter(UnitSnapshot::isPackage)
                .map(u -> u.factor().multiply(BigDecimal.valueOf(u.sealedCount())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** stock − Σ(sealed × factor). */
    public BigDecimal looseQty() {
        return stockBaseQty.subtract(sealedBaseQty());
    }

    public Optional<UnitSnapshot> unit(Long unitId) {
        return units.stream().filter(u -> u.unitId().equals(unitId)).findFirst();
    }

    /** Effective mode: PIECE products are always sold in whole numbers (BR-4). */
    public SaleMode effectiveSaleMode() {
        return baseUnit == BaseUnit.PIECE ? SaleMode.WHOLE_UNIT : saleMode;
    }
}
