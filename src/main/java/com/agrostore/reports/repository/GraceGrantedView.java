package com.agrostore.reports.repository;

import java.math.BigDecimal;

/**
 * FIN-03's two grace figures for debts opened in the period. {@code graceValueEstimate} is an
 * estimate by construction and is flagged as one in the response: {@code customer_debts} stores
 * no rate, so it can only use the customer's <em>current</em> rate, and the principal moves over
 * the life of the debt.
 */
public interface GraceGrantedView {

    Long getGraceDaysGranted();

    BigDecimal getGraceValueEstimate();
}
