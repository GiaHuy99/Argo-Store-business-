package com.agrostore.inventory.exception;

public class IdempotencyKeyReusedException extends InventoryBusinessException {
    public IdempotencyKeyReusedException(String key) {
        super(422, "IDEMPOTENCY_KEY_REUSED",
              "Idempotency-Key '" + key + "' was already used with a different request body");
    }
}
