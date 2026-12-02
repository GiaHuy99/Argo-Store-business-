package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.persistence.DebtStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One debt row: the shape of {@code GET /customers/{id}/debts} and of a new opening balance. */
public record CustomerDebtResponse(
        Long id,
        Long customerId,
        DebtOriginType originType,
        Long originSaleId,
        BigDecimal principalAmount,
        BigDecimal principalRemaining,
        BigDecimal interestAccrued,
        BigDecimal interestRemaining,
        LocalDate openedOn,
        LocalDate dueDate,
        int graceDaysGranted,
        LocalDate lastAccrualDate,
        DebtStatus status
) {

    public static CustomerDebtResponse from(CustomerDebt debt) {
        return new CustomerDebtResponse(
                debt.getId(),
                debt.getCustomer().getId(),
                debt.getOriginType(),
                debt.getOriginSale() == null ? null : debt.getOriginSale().getId(),
                debt.getPrincipalAmount(),
                debt.getPrincipalRemaining(),
                debt.getInterestAccrued(),
                debt.getInterestRemaining(),
                debt.getOpenedOn(),
                debt.getDueDate(),
                debt.getGraceDaysGranted(),
                debt.getLastAccrualDate(),
                debt.getStatus());
    }
}
