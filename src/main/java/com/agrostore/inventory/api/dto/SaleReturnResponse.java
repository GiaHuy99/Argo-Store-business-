package com.agrostore.inventory.api.dto;

import com.agrostore.debt.service.IDebtReturnService.ReturnDebtEffect;
import com.agrostore.inventory.persistence.SaleReturn;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DEBT-08 added the last three fields so the counter screen can say "trừ nợ gốc 1.200.000,
 * trả khách 0, còn nợ lãi 45.000". {@code interestStillOwed} is the debt's interest
 * <em>after</em> the return — unchanged by it (D18), shown only so nobody tells the customer
 * they are clear while interest is still owed.
 */
public record SaleReturnResponse(
        Long id,
        Long originalSaleId,
        String transactionRef,
        Long lineItemId,
        BigDecimal returnQty,
        BigDecimal baseQtyRestored,
        int restoredSealedCount,
        BigDecimal refundAmount,
        LocalDateTime returnedAt,
        String reason,
        BigDecimal debtReduced,
        BigDecimal cashRefund,
        BigDecimal interestStillOwed
) {
    public static SaleReturnResponse from(SaleReturn saleReturn, ReturnDebtEffect effect) {
        return new SaleReturnResponse(
                saleReturn.getId(),
                saleReturn.getOriginalSale().getId(),
                saleReturn.getOriginalSale().getTransactionRef(),
                saleReturn.getLineItem().getId(),
                saleReturn.getReturnQty(),
                saleReturn.getBaseQtyRestored(),
                saleReturn.getRestoredSealedCount(),
                saleReturn.getRefundAmount(),
                saleReturn.getReturnedAt(),
                saleReturn.getReason(),
                effect.debtReduced(),
                effect.cashRefund(),
                effect.interestStillOwed()
        );
    }
}
