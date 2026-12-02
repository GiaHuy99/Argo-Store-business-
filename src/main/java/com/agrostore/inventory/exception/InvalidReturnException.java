package com.agrostore.inventory.exception;

public class InvalidReturnException extends InventoryBusinessException {
    public InvalidReturnException(String message) {
        super(422, "INVALID_RETURN", message);
    }
}
