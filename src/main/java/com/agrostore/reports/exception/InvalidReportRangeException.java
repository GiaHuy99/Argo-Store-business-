package com.agrostore.reports.exception;

/** TRD §6.3: {@code to < from} is a caller mistake, not an empty period. 400 INVALID_REPORT_RANGE. */
public class InvalidReportRangeException extends ReportsBusinessException {

    public InvalidReportRangeException(String message) {
        super(400, "INVALID_REPORT_RANGE", message);
    }
}
