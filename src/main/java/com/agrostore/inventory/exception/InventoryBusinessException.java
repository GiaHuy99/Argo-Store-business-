package com.agrostore.inventory.exception;

/**
 * Base class for INV-06 business errors. Plain Java (no Spring) so the pure
 * domain package can throw it. GlobalExceptionHandler maps it to
 * {status, error, message, code[, detail]} (contracts INV-06 D9).
 */
public class InventoryBusinessException extends RuntimeException {

    private final int status;
    private final String code;
    private final String detail;

    public InventoryBusinessException(int status, String code, String detail, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.detail = detail;
    }

    public InventoryBusinessException(int status, String code, String message) {
        this(status, code, null, message);
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public String getDetail() {
        return detail;
    }

    /** Kept for compatibility with callers of the old ResponseStatusException API. */
    public String getReason() {
        return getMessage();
    }
}
