package com.agrostore.reports.exception;

/**
 * Base class for FIN-01…09 report errors. Plain Java (no Spring) so the pure
 * {@code reports.domain} package can throw it, exactly like
 * {@code DebtBusinessException} (D-F7). {@code GlobalExceptionHandler} maps it to
 * {status, error, message, code[, detail]} — the same body the debt and inventory
 * modules already return, so the frontend needs no new error shape.
 */
public class ReportsBusinessException extends RuntimeException {

    private final int status;
    private final String code;
    private final String detail;

    public ReportsBusinessException(int status, String code, String detail, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.detail = detail;
    }

    public ReportsBusinessException(int status, String code, String message) {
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
