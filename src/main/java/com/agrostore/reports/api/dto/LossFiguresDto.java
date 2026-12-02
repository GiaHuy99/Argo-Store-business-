package com.agrostore.reports.api.dto;

import java.math.BigDecimal;

/**
 * The three loss lines of TRD §6.2, kept out of {@code netCogs} and out of {@code netProfit} so
 * each one stays visible instead of being buried in the cost of goods (FIN-06, D-F6).
 *
 * @param shrinkageCost      value of the 2 % weighing loss booked on receipts in the period
 * @param principalWrittenOff principal given up by write-offs, read from the ledger and never from
 *                            {@code customer_debts.status} (TRD §6.7 item 2)
 * @param refundAmount        money refunded on returns in the period; the same figure as
 *                            {@code accrued.refunds}, repeated here so the loss picture is complete
 */
public record LossFiguresDto(
        BigDecimal shrinkageCost,
        BigDecimal principalWrittenOff,
        BigDecimal refundAmount) {
}
