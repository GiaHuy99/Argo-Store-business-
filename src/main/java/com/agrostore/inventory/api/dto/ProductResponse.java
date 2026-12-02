package com.agrostore.inventory.api.dto;

import com.agrostore.inventory.persistence.Product;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ProductResponse(
        Long id,
        String name,
        String category,
        String productType,
        String baseUnit,
        String saleMode,
        BigDecimal stockBaseQty,
        BigDecimal avgCostPriceBase,
        String description,
        boolean isActive,
        LocalDateTime createdAt,
        StockBreakdownResponse stockBreakdown,
        List<PackagingUnitResponse> packagingUnits
) {
    public static ProductResponse from(Product product, StockBreakdownResponse breakdown,
                                       List<PackagingUnitResponse> units) {
        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getCategory(),
                product.getProductType(),
                product.getBaseUnit().name(),
                product.getSaleMode().name(),
                product.getStockBaseQty(),
                product.getAvgCostPriceBase(),
                product.getDescription(),
                product.isActive(),
                product.getCreatedAt(),
                breakdown,
                units
        );
    }
}
