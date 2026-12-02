package com.agrostore.customers.api.dto;

import com.agrostore.customers.persistence.Customer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

public record CustomerResponse(
        Long id,
        String fullName,
        String phone,
        String homeAddress,
        BigDecimal creditLimit,
        BigDecimal debtInterestRate,
        Integer debtInterestGraceDays,
        LocalDateTime createdAt,
        String notes,
        boolean isActive,
        BigDecimal totalCropAreaHa
) {
    public static CustomerResponse from(Customer customer) {
        return from(customer, BigDecimal.ZERO);
    }

    public static CustomerResponse from(Customer customer, BigDecimal totalCropAreaHa) {
        return new CustomerResponse(
                customer.getId(),
                customer.getFullName(),
                customer.getPhone(),
                customer.getHomeAddress(),
                customer.getCreditLimit(),
                customer.getDebtInterestRate(),
                customer.getDebtInterestGraceDays(),
                customer.getCreatedAt(),
                customer.getNotes(),
                customer.isActive(),
                totalCropAreaHa.setScale(4, RoundingMode.HALF_UP));
    }
}
