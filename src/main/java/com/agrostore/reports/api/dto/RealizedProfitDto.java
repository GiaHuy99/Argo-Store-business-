package com.agrostore.reports.api.dto;

import java.math.BigDecimal;

/**
 * The cash-realized column of TRD §6.3 (FIN-04, D-F5c) — the net cash actually received against
 * the period's sales, and the cost apportioned to that cash.
 *
 * <p>{@code realizedRevenue} sums three kinds of dated cash event: what was settled at the counter
 * on the sale's own date, each debt-payment allocation on its {@code paid_on} (reversals
 * subtracting), and minus the cash part of each refund on its {@code returned_at} — a refund
 * credited against outstanding debt (DEBT-08) moves no cash and so changes nothing here. No ratio
 * takes part in the revenue; only {@code realizedCogs} is apportioned, per event, at that event's
 * own date. Principal recovered on opening balances stays on its own line and nowhere else.
 *
 * @param recoveredOpeningBalance principal recovered on {@code OPENING_BALANCE} debts — its own
 *                                line, never sales profit: no revenue or cost exists behind it
 *                                (TRD §6.7 item 1)
 * @param interestCollected       the same value as in the accrued column, repeated on purpose (§6.3)
 */
public record RealizedProfitDto(
        BigDecimal realizedRevenue,
        BigDecimal realizedCogs,
        BigDecimal realizedSalesProfit,
        BigDecimal recoveredOpeningBalance,
        BigDecimal interestCollected,
        BigDecimal netProfit,
        BigDecimal marginPercent) {
}
