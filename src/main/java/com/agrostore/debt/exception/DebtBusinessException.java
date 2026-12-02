package com.agrostore.debt.exception;

/**
 * Base class for DEBT-01…13 business errors. Plain Java (no Spring) so the pure
 * {@code debt.domain} package and the entities can throw it. GlobalExceptionHandler
 * maps it to {status, error, message, code[, detail]} (contracts §F).
 */
public class DebtBusinessException extends RuntimeException {

    private final int status;
    private final String code;
    private final String detail;

    public DebtBusinessException(int status, String code, String detail, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.detail = detail;
    }

    public DebtBusinessException(int status, String code, String message) {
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
}
