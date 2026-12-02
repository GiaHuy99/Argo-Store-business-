package com.agrostore.inventory.api.dto;

import com.agrostore.inventory.persistence.StockReceipt;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

public record StockReceiptResponse(
        Long id,
        Long productId,
        String productName,
        String productBaseUnit,
        Long packagingUnitId,
        String packagingUnitName,
        BigDecimal receivedQty,
        BigDecimal receivedBaseQty,
        BigDecimal shrinkageRate,
        BigDecimal shrinkageBaseQty,
        BigDecimal shrinkageCost,
        int sealedAdded,
        BigDecimal purchasePricePerUnit,
        BigDecimal previousAvgCost,
        BigDecimal newAvgCost,
        LocalDateTime receivedAt,
        String notes
) {
    /** sealedAdded is derived: whole packages of a package unit (BR-18). */
    public static StockReceiptResponse from(StockReceipt receipt) {
        int sealedAdded = receipt.getPackagingUnit().isPackage()
                ? receipt.getReceivedQty().setScale(0, RoundingMode.FLOOR).intValue()
                : 0;
        return new StockReceiptResponse(
                receipt.getId(),
                receipt.getProduct().getId(),
                receipt.getProduct().getName(),
                receipt.getProduct().getBaseUnit().name(),
                receipt.getPackagingUnit().getId(),
                receipt.getPackagingUnit().getUnitName(),
                receipt.getReceivedQty(),
                receipt.getReceivedBaseQty(),
                receipt.getShrinkageRate(),
                receipt.getShrinkageBaseQty(),
                receipt.getShrinkageCost(),
                sealedAdded,
                receipt.getPurchasePricePerUnit(),
                receipt.getPreviousAvgCost(),
                receipt.getNewAvgCost(),
                receipt.getReceivedAt(),
                receipt.getNotes()
        );
    }
}
