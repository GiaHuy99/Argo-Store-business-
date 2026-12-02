package com.agrostore.debt.api.dto;

import com.agrostore.debt.domain.Money;
import com.agrostore.debt.repository.CustomerDebtListAggregate;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One row of the store-wide debt list — {@code GET /api/v1/debt}. Built from the
 * {@code customers} balance caches plus two aggregate queries for the whole page, so the
 * ledger is never walked.
 *
 * @param balance {@code principal + interest - storeCredit}, clamped at zero: store credit is
 *                never reported as a negative balance (D6, the same rule as
 *                {@link DebtSummaryResponse})
 */
public record CustomerDebtListResponse(
        Long customerId,
        String customerName,
        String phone,
        BigDecimal balance,
        BigDecimal principalRemaining,
        BigDecimal interestRemaining,
        BigDecimal storeCredit,
        int openDebtCount,
        LocalDate oldestDueDate,
        long daysOverdue,
        BigDecimal overdueAmount,
        LocalDate lastPaymentOn
) {

    public static CustomerDebtListResponse of(CustomerDebtListAggregate row,
                                              BigDecimal balance,
                                              long daysOverdue,
                                              LocalDate lastPaymentOn) {
        return new CustomerDebtListResponse(
                row.customerId(),
                row.customerName(),
                row.phone(),
                balance,
                Money.of(row.principalRemaining()),
                Money.of(row.interestRemaining()),
                Money.of(row.storeCredit()),
                row.openDebtCount() == null ? 0 : row.openDebtCount().intValue(),
                row.oldestDueDate(),
                daysOverdue,
                Money.of(row.overdueAmount()),
                lastPaymentOn);
    }
}
