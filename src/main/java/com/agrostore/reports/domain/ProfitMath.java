package com.agrostore.reports.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The two arithmetic rules of TRD §6.4, in one place and in {@code BigDecimal} only.
 *
 * <p>Per-line {@code ROUND(qty × cost, 2)} happens in SQL (D-F3) so that the report total
 * equals the sum of the lines the user sees; what is left for Java is normalising a SQL
 * {@code SUM} to 2 dp and the one division in the module.
 */
public final class ProfitMath {

    public static final int SCALE = 2;
    public static final int QTY_SCALE = 4;
    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private ProfitMath() {
    }

    /** A money figure at the stored scale; a {@code SUM} over no rows ({@code null}) is zero. */
    public static BigDecimal money(BigDecimal value) {
        return value == null ? ZERO : value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    /**
     * {@code profit / revenue × 100}, 2 dp, HALF_UP — and {@code null} when there is no revenue.
     * Never {@code 0}: "0 % margin" and "nothing was sold" are different facts, and a zero
     * denominator is not a rounding problem (TRD §6.4, brief).
     */
    public static BigDecimal marginPercent(BigDecimal profit, BigDecimal revenue) {
        if (revenue == null || revenue.signum() == 0) {
            return null;
        }
        return money(profit).multiply(HUNDRED)
                .divide(revenue, SCALE, RoundingMode.HALF_UP);
    }

    /**
     * A quantity in base units at the stored scale of {@code NUMERIC(16,4)}; a {@code SUM} over
     * no rows ({@code null}) is zero. Quantities are <em>not</em> money and must not be rounded
     * to 2 dp: 500 g of a product sold by the gram is a real figure.
     */
    public static BigDecimal quantity(BigDecimal value) {
        return value == null
                ? BigDecimal.ZERO.setScale(QTY_SCALE, RoundingMode.HALF_UP)
                : value.setScale(QTY_SCALE, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ FIN-10 (D-X5, contract §F)

    /**
     * The allowance held back against revenue: {@code round(netRevenue × rate, 2)} HALF_UP.
     *
     * <p>The rate is configuration ({@code agrostore.reports.revenue-allowance-rate}), never a
     * literal (D-X6). {@code 0.00} and never {@code null} at zero revenue — the allowance line is
     * always shown, a missing allowance and a zero allowance are not different facts here.
     *
     * <p>This is <b>not</b> the weighing shrinkage of {@code losses.shrinkageCost}, which is a
     * cost actually booked on stock receipts (D-X7).
     *
     * <p><b>Floored at zero.</b> Net revenue goes negative in a month whose refunds exceed its
     * sales, and {@code 2 %} of a negative figure would be a negative allowance — i.e. a credit
     * that <em>raises</em> the month's net profit, because {@code netProfitForMonth} subtracts
     * this value. An allowance is a provision held back against revenue: with no net revenue
     * there is nothing to hold back, and it must never pay the shop. So a non-positive net
     * revenue yields {@code 0.00} and the loss in that month is carried by the negative
     * {@code netRevenue − netCogs} alone, where it belongs.
     */
    public static BigDecimal revenueAllowanceLoss(BigDecimal netRevenue, BigDecimal rate) {
        if (netRevenue == null || rate == null || netRevenue.signum() <= 0) {
            return ZERO;
        }
        return money(netRevenue.multiply(rate));
    }

    /**
     * The dashboard's bottom line (contract §F, the one definition):
     * {@code netRevenue − netCogs − otherExpenses − revenueAllowanceLoss − electricityCost}, 2 dp
     * HALF_UP.
     *
     * <p>It starts from {@code netRevenue − netCogs} (= {@code accrued.salesProfit}) and therefore
     * <b>excludes</b> collected interest, weighing shrinkage and written-off principal. It is
     * <b>not</b> {@code netProfitAfterLosses} minus expenses — those are two different statements,
     * and conflating them was the single defect this formula was pinned to prevent.
     *
     * <p>A negative result is legitimate and is returned as such: a month that lost money must
     * read as a loss, never as {@code 0}.
     */
    public static BigDecimal netProfitForMonth(BigDecimal netRevenue, BigDecimal netCogs,
                                               BigDecimal otherExpenses,
                                               BigDecimal revenueAllowanceLoss,
                                               BigDecimal electricityCost) {
        return money(money(netRevenue)
                .subtract(money(netCogs))
                .subtract(money(otherExpenses))
                .subtract(money(revenueAllowanceLoss))
                .subtract(money(electricityCost)));
    }
}
