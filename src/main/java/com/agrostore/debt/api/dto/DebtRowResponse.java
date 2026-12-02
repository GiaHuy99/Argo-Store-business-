package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.repository.DebtRowAggregate;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One individual debt of the store-wide per-debt list — {@code GET /api/v1/debt/debts}.
 *
 * <p>Unlike {@link CustomerDebtListResponse} (one aggregated row per customer) this is the
 * raw {@code customer_debts} row, including {@code SETTLED} and {@code WRITTEN_OFF} debts.
 *
 * @param balance      {@code principalRemaining + interestRemaining} for this debt alone;
 *                     store credit is a customer-level notion and is not applied here
 * @param daysOverdue  0 unless the debt is OPEN, past its due date and still has a remainder
 */
public record DebtRowResponse(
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
        BigDecimal balance,
        LocalDate openedOn,
        LocalDate dueDate,
        int graceDaysGranted,
        long daysOverdue,
        LocalDate lastAccruedThrough) {

    public static DebtRowResponse of(DebtRowAggregate row, BigDecimal balance, long daysOverdue) {
        return new DebtRowResponse(
                row.debtId(), row.customerId(), row.customerName(), row.phone(),
                row.status(), row.originType(), row.originSaleId(),
                row.originalAmount(), row.principalRemaining(), row.interestRemaining(),
                balance, row.openedOn(), row.dueDate(),
                row.graceDaysGranted() == null ? 0 : row.graceDaysGranted(),
                daysOverdue, row.lastAccruedThrough());
    }
}
