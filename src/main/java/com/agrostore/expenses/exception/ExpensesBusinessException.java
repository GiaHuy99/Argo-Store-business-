package com.agrostore.expenses.exception;

import org.springframework.http.HttpStatus;

import java.time.YearMonth;

/**
 * FIN-10 domain errors. Plain Java (no Spring annotations on the type) so the service layer
 * can throw it without caring about the web layer, exactly like
 * {@code ReportsBusinessException} and {@code DebtBusinessException}.
 * {@code GlobalExceptionHandler} maps it to {@code {timestamp, status, error, message,
 * code[, detail]}} — the body the frontend already understands, so no new error shape.
 *
 * <p>Deliberately not {@code ResponseStatusException}: that handler strips the message, and
 * the expenses screen needs the code to tell "no record for that month" from "that month is
 * not a month".
 */
public class ExpensesBusinessException extends RuntimeException {

    public static final String MONTHLY_EXPENSE_NOT_FOUND = "MONTHLY_EXPENSE_NOT_FOUND";
    public static final String INVALID_EXPENSE_MONTH = "INVALID_EXPENSE_MONTH";
    public static final String EXPENSE_RANGE_TOO_BROAD = "EXPENSE_RANGE_TOO_BROAD";
    public static final String INVALID_EXPENSE_AMOUNT = "INVALID_EXPENSE_AMOUNT";
    public static final String MONTHLY_EXPENSE_CONFLICT = "MONTHLY_EXPENSE_CONFLICT";

    private final int status;
    private final String code;
    private final String detail;

    public ExpensesBusinessException(int status, String code, String detail, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.detail = detail;
    }

    public ExpensesBusinessException(int status, String code, String message) {
        this(status, code, null, message);
    }

    public static ExpensesBusinessException monthNotFound(YearMonth month) {
        return new ExpensesBusinessException(HttpStatus.NOT_FOUND.value(), MONTHLY_EXPENSE_NOT_FOUND,
                month.toString(), "Chưa có chi phí nào được ghi cho tháng " + month);
    }

    public static ExpensesBusinessException invalidMonth(String raw) {
        return new ExpensesBusinessException(HttpStatus.BAD_REQUEST.value(), INVALID_EXPENSE_MONTH,
                raw, "Tháng không hợp lệ, cần dạng YYYY-MM");
    }

    public static ExpensesBusinessException invalidRange(YearMonth from, YearMonth to) {
        return new ExpensesBusinessException(HttpStatus.BAD_REQUEST.value(), INVALID_EXPENSE_MONTH,
                from + ".." + to, "Tháng bắt đầu phải trước hoặc bằng tháng kết thúc");
    }

    public static ExpensesBusinessException rangeTooBroad(int months, int maxMonths) {
        return new ExpensesBusinessException(HttpStatus.BAD_REQUEST.value(), EXPENSE_RANGE_TOO_BROAD,
                months + " > " + maxMonths,
                "Chỉ xem được tối đa " + maxMonths + " tháng trong một lần");
    }

    public static ExpensesBusinessException negativeAmount(String what) {
        return new ExpensesBusinessException(HttpStatus.BAD_REQUEST.value(), INVALID_EXPENSE_AMOUNT,
                what, "Số tiền không được âm");
    }

    /**
     * Two sessions saved the same brand-new month at the same instant: both found no row and both
     * inserted, so {@code uk_moe_period_month} rejected the loser. A retry inside the same
     * transaction is impossible once it is rollback-only, so the loser gets a coded 409 instead of
     * an uncoded 500 and simply saves again — by then the row exists and the upsert updates it.
     */
    public static ExpensesBusinessException concurrentWrite(YearMonth month) {
        return new ExpensesBusinessException(HttpStatus.CONFLICT.value(), MONTHLY_EXPENSE_CONFLICT,
                month.toString(),
                "Tháng " + month + " vừa được người khác lưu. Hãy mở lại tháng này và lưu lần nữa.");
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
