package com.agrostore.reports.repository;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Per-customer accrued goods figures plus the interest paid in the period, next to the
 * <em>current</em> outstanding balances (TRD §6.3 {@code CustomerProfitRow}).
 */
public interface CustomerProfitView {
    Long getCustomerId();
    String getFullName();
    BigDecimal getRevenue();
    BigDecimal getCogs();
    BigDecimal getInterestPaid();
    BigDecimal getOutstandingPrincipal();
    BigDecimal getOutstandingInterest();
    LocalDate getOverdueSince();
}
