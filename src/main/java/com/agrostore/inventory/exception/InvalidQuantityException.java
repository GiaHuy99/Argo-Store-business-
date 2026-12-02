package com.agrostore.inventory.exception;

/** 400 INVALID_QUANTITY (detail = NOT_WHOLE_NUMBER | BELOW_MIN | OFF_STEP | TOO_MANY_DECIMALS) or PIECE_NOT_PARTIAL. */
public class InvalidQuantityException extends InventoryBusinessException {
    public InvalidQuantityException(String detail, String message) {
        super(400, "PIECE_NOT_PARTIAL".equals(detail) ? "PIECE_NOT_PARTIAL" : "INVALID_QUANTITY",
              "PIECE_NOT_PARTIAL".equals(detail) ? null : detail, message);
    }
}
