package com.agrostore.inventory.api.dto;

import com.agrostore.inventory.persistence.SaleLineItem;

import java.math.BigDecimal;
import java.util.List;

public record SaleLineItemResponse(
        Long id,
        int entryIndex,
        Long productId,
        String productName,
        String productBaseUnit,
        Long packagingUnitId,
        String packagingUnitName,
        String saleMode,
        String priceType,
        BigDecimal qty,
        BigDecimal baseQtyDeducted,
        BigDecimal unitPrice,
        BigDecimal costPriceBase,
        BigDecimal subtotal,
        List<PackEventResponse> packEvents
) {
    public static SaleLineItemResponse from(SaleLineItem item) {
        return new SaleLineItemResponse(
                item.getId(),
                item.getEntryIndex(),
                item.getProduct().getId(),
                item.getProduct().getName(),
                item.getProduct().getBaseUnit().name(),
                item.getPackagingUnit().getId(),
                item.getPackagingUnit().getUnitName(),
                item.getSaleMode().name(),
                item.getPriceType().name(),
                item.getQty(),
                item.getBaseQtyDeducted(),
                item.getUnitPrice(),
                item.getCostPriceBase(),
                item.getSubtotal(),
                item.getPackEvents().stream().map(PackEventResponse::from).toList()
        );
    }
}
