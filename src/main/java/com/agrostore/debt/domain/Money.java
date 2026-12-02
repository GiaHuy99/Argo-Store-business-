package com.agrostore.debt.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money rules for the whole debt module (D16): BigDecimal, HALF_UP, scale 2 on every
 * stored amount. Interest is accumulated at {@link #INTEREST_SCALE} and rounded once
 * per (debt, run) — see {@link InterestCalculator}.
 */
public final class Money {

    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    public static final int STORED_SCALE = 2;
    public static final int INTEREST_SCALE = 10;

    private Money() {
    }

    /** Rounds to the stored scale; {@code null} becomes zero. */
    public static BigDecimal of(BigDecimal value) {
        return value == null ? ZERO : value.setScale(STORED_SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal of(String value) {
        return of(new BigDecimal(value));
    }

    public static boolean isZero(BigDecimal value) {
        return value == null || value.signum() == 0;
    }

    public static boolean isPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    public static boolean isNegative(BigDecimal value) {
        return value != null && value.signum() < 0;
    }

    /** The lesser of two amounts, never negative. */
    public static BigDecimal min(BigDecimal a, BigDecimal b) {
        BigDecimal result = a.min(b);
        return result.signum() < 0 ? ZERO : of(result);
    }
}
