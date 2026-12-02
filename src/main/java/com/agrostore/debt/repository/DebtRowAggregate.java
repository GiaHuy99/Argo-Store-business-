package com.agrostore.debt.repository;

import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.persistence.DebtStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One individual {@code customer_debts} row of the store-wide per-debt list
 * ({@code GET /api/v1/debt/debts}), already joined to its customer in SQL so the page costs
 * one query and never touches the lazy {@code customer} / {@code originSale} associations.
 */
public record DebtRowAggregate(
        Long debtId,
        Long customerId,
        String customerName,
        String phone,
        DebtStatus status,
        DebtOriginType originType,
        Long originSaleId,
        BigDecimal originalAmount,
        BigDecimal principalRemaining,
        BigDecimal interestRemaining,
        LocalDate openedOn,
        LocalDate dueDate,
        Integer graceDaysGranted,
        LocalDate lastAccruedThrough) {
}
