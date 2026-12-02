package com.agrostore.reports.repository;

import java.math.BigDecimal;

/**
 * Interest actually received, by {@code debt_payments.paid_on}. A reversal
 * ({@code is_reversal = true}) carries its own positive {@code interest_paid} row dated by the
 * reversal, so it is subtracted (TRD §6.2).
 *
 * <p>{@code allTime} exists because {@code interest.receivable} is explicitly a lifetime figure,
 * not a period one (TRD §6.2, "toàn thời gian").
 */
public interface InterestCollectedView {

    BigDecimal getInPeriod();

    BigDecimal getAllTime();
}
