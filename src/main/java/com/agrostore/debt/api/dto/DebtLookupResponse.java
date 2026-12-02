package com.agrostore.debt.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DEBT-04: one hit of {@code GET /api/v1/debt/lookup?q=}. Built from the {@code customers}
 * balance caches plus one aggregate query over the overdue debts, so ten hits cost two
 * queries however large the book is (contracts §H "Lookup speed").
 *
 * @param balance clamped at zero — store credit is never shown as a negative balance (D6)
 */
public record DebtLookupResponse(
        Long customerId,
        String customerName,
        String phone,
        BigDecimal balance,
        BigDecimal storeCredit,
        BigDecimal overdueAmount,
        long daysOverdue,
        LocalDate overdueSince
) {}
