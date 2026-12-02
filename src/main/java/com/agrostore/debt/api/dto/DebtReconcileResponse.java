package com.agrostore.debt.api.dto;

import com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison;

import java.math.BigDecimal;
import java.util.List;

/**
 * D5 — {@code GET /api/v1/debt/reconcile}. One row per customer whose cached balance
 * disagrees with the live projection of {@code customer_debts}. Read-only: a divergence
 * means a write path is broken, and repairing it silently would destroy the evidence.
 */
public record DebtReconcileResponse(
        Long customerId,
        BigDecimal cachedPrincipal,
        BigDecimal cachedInterest,
        BigDecimal cachedPrepaid,
        BigDecimal cachedBalance,
        BigDecimal projectedPrincipal,
        BigDecimal projectedInterest,
        BigDecimal projectedBalance,
        List<String> problems
) {

    public static DebtReconcileResponse from(BalanceComparison comparison) {
        return new DebtReconcileResponse(
                comparison.customerId(),
                comparison.cachedPrincipal(),
                comparison.cachedInterest(),
                comparison.cachedPrepaid(),
                comparison.cachedBalance(),
                comparison.projectedPrincipal(),
                comparison.projectedInterest(),
                comparison.projectedBalance(),
                comparison.problems());
    }
}
