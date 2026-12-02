package com.agrostore.reports.exception;

/**
 * TRD §6.3: a period longer than {@code agrostore.reports.max-range-days}. The caller is told
 * to narrow the period rather than being served a figure computed over an unbounded scan.
 */
public class ReportRangeTooBroadException extends ReportsBusinessException {

    public ReportRangeTooBroadException(String message) {
        super(400, "REPORT_QUERY_TOO_BROAD", message);
    }
}
