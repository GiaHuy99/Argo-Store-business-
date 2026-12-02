package com.agrostore.inventory.exception;

public class PriceNotConfiguredException extends InventoryBusinessException {
    public PriceNotConfiguredException(String message) {
        super(400, "PRICE_NOT_CONFIGURED", message);
    }
}
