package com.agrostore.debt.repository;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One row of the store-wide debt list ({@code GET /api/v1/debt}), aggregated in the database:
 * the {@code customers} balance caches joined with one grouped pass over the customer's open
 * debts. Keeping the sums in SQL is what keeps the endpoint O(page) instead of O(the book) —
 * the same rule as the DEBT-04 lookup and the DEBT-11 overdue list.
 *
 * @param overdueAmount principal + interest still owed on the debts already past due
 * @param oldestDueDate the due date of the oldest open debt with something still owed; when a
 *                      customer has any overdue debt this is that debt, so it is also the
 *                      days-overdue basis
 * @param openDebtCount open debts with a non-zero remainder
 */
public record CustomerDebtListAggregate(
        Long customerId,
        String customerName,
        String phone,
        BigDecimal principalRemaining,
        BigDecimal interestRemaining,
        BigDecimal storeCredit,
        BigDecimal overdueAmount,
        LocalDate oldestDueDate,
        Long openDebtCount) {
}
