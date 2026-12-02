package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.DebtPayment;
import com.agrostore.debt.persistence.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** DEBT-03 / DEBT-07 receipt, exactly the shape in contracts §F. */
public record DebtPaymentResponse(
        Long id,
        String paymentRef,
        Long customerId,
        String customerName,
        BigDecimal amount,
        BigDecimal interestPaid,
        BigDecimal principalPaid,
        BigDecimal prepaidAmount,
        PaymentMethod method,
        LocalDate paidOn,
        String note,
        boolean isReversal,
        Long reversalOfId,
        Long reversedById,
        List<DebtPaymentAllocationResponse> allocations
) {

    public static DebtPaymentResponse from(DebtPayment payment) {
        return new DebtPaymentResponse(
                payment.getId(),
                payment.getPaymentRef(),
                payment.getCustomer().getId(),
                payment.getCustomer().getFullName(),
                payment.getAmount(),
                payment.getInterestPaid(),
                payment.getPrincipalPaid(),
                payment.getPrepaidAmount(),
                payment.getMethod(),
                payment.getPaidOn(),
                payment.getNote(),
                payment.isReversal(),
                payment.getReversalOf() == null ? null : payment.getReversalOf().getId(),
                payment.getReversedBy() == null ? null : payment.getReversedBy().getId(),
                payment.getAllocations().stream().map(DebtPaymentAllocationResponse::from).toList());
    }
}
