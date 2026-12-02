package com.agrostore.inventory.exception;

/** A stock / sealed-count invariant was broken. Indicates a bug; the transaction rolls back. */
public class InventoryInvariantException extends InventoryBusinessException {
    public InventoryInvariantException(String message) {
        super(500, "INVENTORY_INVARIANT", message);
    }
}
