package com.agrostore.reports.exception;

/**
 * FIN-07: {@code /by-season} was asked for a customer that does not exist. A missing customer is
 * not a bad range — the caller passed a well-formed id for a row that is not there — so this is a
 * 404 with the same {@code CUSTOMER_NOT_FOUND}-shaped body the debt module uses for its own
 * not-found cases ({@code DebtNotFoundException}), not a 400 {@code INVALID_REPORT_RANGE}.
 */
public class ReportCustomerNotFoundException extends ReportsBusinessException {

    public ReportCustomerNotFoundException(long customerId) {
        super(404, "CUSTOMER_NOT_FOUND", "Không tìm thấy khách hàng id=" + customerId);
    }
}
