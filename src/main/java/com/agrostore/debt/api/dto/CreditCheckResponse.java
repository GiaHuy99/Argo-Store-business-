package com.agrostore.debt.api.dto;

import java.math.BigDecimal;

/**
 * DEBT-05 credit check shown by the POS before confirming a sale (contracts §F / §G).
 * Never blocks a preview: {@code exceeded} is a warning that makes
 * {@code creditOverrideReason} mandatory on confirm (D10 of INV-06 stays unchanged).
 *
 * @param currentBalance  the customer's balance today, clamped at zero (D6)
 * @param afterThisSale   the balance if this whole sale went on credit, after store credit
 * @param storeCredit     credit the customer is holding right now
 * @param prepaidApplied  the part of that credit this sale would spend (D17)
 */
public record CreditCheckResponse(
        Long customerId,
        BigDecimal creditLimit,
        BigDecimal currentBalance,
        BigDecimal afterThisSale,
        BigDecimal remainingCredit,
        boolean exceeded,
        BigDecimal overdueAmount,
        long daysOverdue,
        BigDecimal storeCredit,
        BigDecimal prepaidApplied
) {}
