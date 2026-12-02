package com.agrostore.inventory.exception;

import java.math.BigDecimal;

public class InsufficientStockException extends InventoryBusinessException {
    public InsufficientStockException(String productName, BigDecimal available) {
        super(409, "INSUFFICIENT_STOCK",
              "Insufficient stock for product '" + productName + "': available="
                      + (available == null ? "0" : available.stripTrailingZeros().toPlainString()));
    }
}
