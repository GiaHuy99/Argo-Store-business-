package com.agrostore.reports.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ProfitMathTest {

    @Test
    @DisplayName("No revenue ⇒ no margin at all — null, never 0, never a division by zero")
    void marginIsNullWithoutRevenue() {
        assertThat(ProfitMath.marginPercent(new BigDecimal("50000"), BigDecimal.ZERO)).isNull();
        assertThat(ProfitMath.marginPercent(new BigDecimal("50000"), null)).isNull();
        assertThat(ProfitMath.marginPercent(BigDecimal.ZERO, new BigDecimal("0.00"))).isNull();
    }

    @Test
    @DisplayName("Margin is a percentage at 2 dp, HALF_UP, and stays signed when the period lost money")
    void marginIsTwoDecimalsAndSigned() {
        assertThat(ProfitMath.marginPercent(new BigDecimal("30000"), new BigDecimal("200000")))
                .isEqualByComparingTo("15.00");
        assertThat(ProfitMath.marginPercent(new BigDecimal("1"), new BigDecimal("3")))
                .isEqualByComparingTo("33.33");
        assertThat(ProfitMath.marginPercent(new BigDecimal("-5000"), new BigDecimal("100000")))
                .isEqualByComparingTo("-5.00");
    }

    @Test
    @DisplayName("A null SUM from an empty period reads as 0.00, not NPE")
    void nullSumBecomesZero() {
        assertThat(ProfitMath.money(null)).isEqualByComparingTo("0.00");
        assertThat(ProfitMath.money(null).scale()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ FIN-10 (contract §F, D-X5)

    private static final BigDecimal RATE_2_PERCENT = new BigDecimal("0.02");

    @Test
    @DisplayName("FIN-10 §F — netProfitForMonth equals the formula to the cent on a hand-computed month")
    void netProfitForMonthMatchesTheFormulaToTheCent() {
        // Hand-computed fixture, every figure as the owner would read it off the statement:
        //   net revenue                 12 500 000.00
        //   − net COGS                   9 400 000.00  ⇒ goods margin 3 100 000.00
        //   − other expenses             1 250 000.00  ⇒             1 850 000.00
        //   − allowance 2 % of revenue     250 000.00  ⇒             1 600 000.00
        //   − electricity                  380 000.00  ⇒             1 220 000.00
        BigDecimal netRevenue = new BigDecimal("12500000.00");
        BigDecimal netCogs = new BigDecimal("9400000.00");
        BigDecimal otherExpenses = new BigDecimal("1250000.00");
        BigDecimal electricity = new BigDecimal("380000.00");

        BigDecimal allowance = ProfitMath.revenueAllowanceLoss(netRevenue, RATE_2_PERCENT);
        assertThat(allowance).isEqualByComparingTo("250000.00");

        BigDecimal netProfitForMonth = ProfitMath.netProfitForMonth(
                netRevenue, netCogs, otherExpenses, allowance, electricity);

        assertThat(netProfitForMonth).isEqualByComparingTo("1220000.00");
        assertThat(netProfitForMonth.scale()).isEqualTo(2);
        // It starts from netRevenue − netCogs, so it is the goods margin minus the three
        // expense lines — never netProfitAfterLosses minus expenses (contract §F).
        assertThat(netProfitForMonth).isEqualByComparingTo(
                netRevenue.subtract(netCogs).subtract(otherExpenses)
                        .subtract(allowance).subtract(electricity));
    }

    @Test
    @DisplayName("FIN-10 §F — the allowance is netRevenue × rate at 2 dp HALF_UP, .005 rounding up")
    void allowanceIsRevenueTimesRateHalfUp() {
        assertThat(ProfitMath.revenueAllowanceLoss(new BigDecimal("200000.00"), RATE_2_PERCENT))
                .isEqualByComparingTo("4000.00");
        // 1000.25 × 0.02 = 20.0050 exactly — the HALF_UP boundary, so it must round up, not down.
        assertThat(ProfitMath.revenueAllowanceLoss(new BigDecimal("1000.25"), RATE_2_PERCENT))
                .isEqualByComparingTo("20.01");
        // One cent below the boundary still rounds down, so the case above is really the boundary.
        assertThat(ProfitMath.revenueAllowanceLoss(new BigDecimal("1000.24"), RATE_2_PERCENT))
                .isEqualByComparingTo("20.00");
        // The rate is configuration (D-X6): a different rate is a different figure.
        assertThat(ProfitMath.revenueAllowanceLoss(new BigDecimal("200000.00"), new BigDecimal("0.05")))
                .isEqualByComparingTo("10000.00");
    }

    @Test
    @DisplayName("FIN-10 — a refund-heavy month's negative revenue yields no allowance, never a credit")
    void allowanceIsFlooredAtZeroOnNegativeRevenue() {
        // Refunds exceeded sales. 2 % of -5 000 000 would be -100 000, and netProfitForMonth
        // SUBTRACTS the allowance — so an unfloored allowance would add 100 000 to the month's
        // profit and make a bad month look better. An allowance must never pay the shop.
        BigDecimal negativeRevenue = new BigDecimal("-5000000.00");
        assertThat(ProfitMath.revenueAllowanceLoss(negativeRevenue, RATE_2_PERCENT))
                .isEqualByComparingTo("0.00");

        // The loss is carried by netRevenue − netCogs alone, with nothing added back.
        BigDecimal allowance = ProfitMath.revenueAllowanceLoss(negativeRevenue, RATE_2_PERCENT);
        assertThat(ProfitMath.netProfitForMonth(negativeRevenue, BigDecimal.ZERO,
                BigDecimal.ZERO, allowance, new BigDecimal("520000.00")))
                .isEqualByComparingTo("-5520000.00");
    }

    @Test
    @DisplayName("FIN-10 — zero revenue gives an allowance of 0.00, never null (only marginPercent is nullable)")
    void allowanceIsZeroNotNullWithoutRevenue() {
        BigDecimal zeroRevenue = ProfitMath.revenueAllowanceLoss(BigDecimal.ZERO, RATE_2_PERCENT);
        assertThat(zeroRevenue).isNotNull().isEqualByComparingTo("0.00");
        assertThat(zeroRevenue.scale()).isEqualTo(2);
        assertThat(ProfitMath.revenueAllowanceLoss(null, RATE_2_PERCENT)).isEqualByComparingTo("0.00");
        assertThat(ProfitMath.revenueAllowanceLoss(new BigDecimal("200000.00"), null))
                .isEqualByComparingTo("0.00");

        // An empty month is all zeros, and the bottom line is 0.00 rather than null.
        assertThat(ProfitMath.netProfitForMonth(null, null, null, null, null))
                .isNotNull()
                .isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("FIN-10 §F — a month that lost money stays negative and is never clamped to 0")
    void netProfitForMonthStaysNegative() {
        BigDecimal loss = ProfitMath.netProfitForMonth(
                new BigDecimal("1000000.00"), new BigDecimal("900000.00"),
                new BigDecimal("200000.00"), new BigDecimal("20000.00"),
                new BigDecimal("100000.00"));

        assertThat(loss).isEqualByComparingTo("-220000.00");
        assertThat(loss.signum()).isNegative();

        // Expenses alone, with nothing sold, are a loss of exactly those expenses.
        assertThat(ProfitMath.netProfitForMonth(BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("4150000.00"), BigDecimal.ZERO, new BigDecimal("380000.00")))
                .isEqualByComparingTo("-4530000.00");
    }
}
