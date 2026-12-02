package com.agrostore.reports.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One row of {@code GET /by-customer} (TRD §6.3, FIN-08). The field list is the contract.
 *
 * <p>{@code revenue}, {@code cogs} and {@code goodsMargin} are accrued figures for the period;
 * {@code interestPaid} is the interest this customer actually paid in the period (reversals
 * subtracting), read from {@code debt_payments} exactly as {@code interest.collected} is, so the
 * two can never disagree. {@code totalContribution = goodsMargin + interestPaid} — the single
 * honest answer to "is this customer worth the credit I give him".
 *
 * <p>{@code outstandingPrincipal} / {@code outstandingInterest} / {@code overdueSince} are
 * <b>current</b> balances, not period figures: they come from the {@code customers} caches the
 * debt ledger maintains, so the report shows the same numbers as the debt screens.
 */
public record CustomerProfitRow(
        Long customerId,
        String fullName,
        BigDecimal revenue,
        BigDecimal cogs,
        BigDecimal goodsMargin,
        BigDecimal interestPaid,
        BigDecimal totalContribution,
        BigDecimal outstandingPrincipal,
        BigDecimal outstandingInterest,
        LocalDate overdueSince) {
}
