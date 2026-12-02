package com.agrostore.inventory.api.dto;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.inventory.persistence.SaleTransaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * DEBT-01 (contracts §F): the response now also says who bought and how the sale was
 * settled. The invariant {@code totalAmount = prepaidApplied + amountPaid + debtAmount}
 * always holds (D16).
 */
public record SaleTransactionResponse(
        Long id,
        String transactionRef,
        String status,
        BigDecimal totalAmount,
        BigDecimal totalCost,
        LocalDateTime createdAt,
        Long customerId,
        String customerName,
        BigDecimal amountPaid,
        BigDecimal prepaidApplied,
        BigDecimal debtAmount,
        LocalDate dueDate,
        String paymentMethod,
        List<SaleLineItemResponse> lineItems
) {
    public static SaleTransactionResponse from(SaleTransaction transaction,
                                               List<SaleLineItemResponse> lineItems) {
        Customer customer = transaction.getCustomer();
        return new SaleTransactionResponse(
                transaction.getId(),
                transaction.getTransactionRef(),
                transaction.getStatus().name(),
                transaction.getTotalAmount(),
                transaction.getTotalCost(),
                transaction.getCreatedAt(),
                customer == null ? null : customer.getId(),
                customer == null ? null : customer.getFullName(),
                transaction.getAmountPaid(),
                transaction.getPrepaidApplied(),
                transaction.getDebtAmount(),
                transaction.getDueDate(),
                transaction.getPaymentMethod() == null ? null : transaction.getPaymentMethod().name(),
                lineItems
        );
    }
}
