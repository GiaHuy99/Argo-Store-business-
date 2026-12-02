package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.DebtPaymentAllocation;

import java.math.BigDecimal;

/** What one payment did to one debt (contracts §F / §G). */
public record DebtPaymentAllocationResponse(Long debtId, BigDecimal interestPaid,
                                            BigDecimal principalPaid) {

    public static DebtPaymentAllocationResponse from(DebtPaymentAllocation allocation) {
        return new DebtPaymentAllocationResponse(allocation.getDebt().getId(),
                allocation.getInterestPaid(), allocation.getPrincipalPaid());
    }
}
