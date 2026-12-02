package com.agrostore.debt.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DEBT-06. The nightly interest run, one customer at a time (D13) so a long run never
 * blocks the counter and a failure on one customer never rolls back the rest.
 *
 * <p>{@code today} is always passed in rather than read from a clock inside, so the
 * scheduler owns the time zone and tests can move time with a fixed {@code Clock}.
 */
public interface IInterestAccrualService {

    /**
     * Accrues {@code (last_accrual_date, today]} on every accruable debt of one customer in
     * <b>its own transaction</b>: locks the customer (D12), writes one
     * {@code INTEREST_ACCRUED} entry per debt that accrued, advances the watermark even when
     * the interest rounds to zero (D8), adds what waivers skipped to their
     * {@code interest_forgone} (D19) and refreshes {@code overdue_since}.
     */
    CustomerAccrual accrueForCustomer(Long customerId, LocalDate today);

    /** What one customer's run did — the counters the scheduler logs. */
    record CustomerAccrual(Long customerId, int debtsProcessed, int entriesWritten,
                           BigDecimal interestCharged, BigDecimal interestWaived) {
    }
}
