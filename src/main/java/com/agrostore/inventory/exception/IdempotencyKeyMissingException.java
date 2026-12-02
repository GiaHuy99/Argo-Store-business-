package com.agrostore.inventory.exception;

public class IdempotencyKeyMissingException extends InventoryBusinessException {
    public IdempotencyKeyMissingException(String message) {
        super(400, "IDEMPOTENCY_KEY_MISSING", message);
    }
}
