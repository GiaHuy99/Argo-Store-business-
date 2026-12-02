package com.agrostore.inventory.service;

import com.agrostore.inventory.domain.StockSnapshot;
import com.agrostore.inventory.domain.UnitSnapshot;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.ProductPackagingUnit;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Maps entities to the immutable domain snapshots and writes allocation results back. */
final class InventorySnapshots {

    private InventorySnapshots() {
    }

    static StockSnapshot of(Product product, List<ProductPackagingUnit> units) {
        List<UnitSnapshot> active = units.stream()
                .filter(ProductPackagingUnit::isActive)
                .sorted(Comparator.comparing(ProductPackagingUnit::getId))
                .map(InventorySnapshots::unit)
                .toList();
        return new StockSnapshot(product.getId(), product.getName(), product.getBaseUnit(),
                product.getSaleMode(), product.getStockBaseQty(), active);
    }

    static UnitSnapshot unit(ProductPackagingUnit u) {
        return new UnitSnapshot(u.getId(), u.getUnitName(), u.getConversionFactor(), u.isPackage(),
                u.getSealedCount(), u.getWholePackagePrice(), u.getPartialPrice(),
                u.getMinSaleQty(), u.getQtyStep());
    }

    /** Applies the final snapshot to the locked entities (stock balance + sealed counts). */
    static void apply(StockSnapshot after, Product product, List<ProductPackagingUnit> units) {
        product.applyAllocatedStock(after.stockBaseQty());
        Map<Long, UnitSnapshot> byId = after.units().stream()
                .collect(Collectors.toMap(UnitSnapshot::unitId, Function.identity()));
        for (ProductPackagingUnit u : units) {
            UnitSnapshot s = byId.get(u.getId());
            if (s != null && s.sealedCount() != u.getSealedCount()) {
                u.applySealedCount(s.sealedCount());
            }
        }
    }
}
