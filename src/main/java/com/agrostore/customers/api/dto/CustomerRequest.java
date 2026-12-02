package com.agrostore.customers.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CustomerRequest(
        @NotBlank @Size(max = 100) String fullName,
        @Size(max = 20) String phone,
        String homeAddress,
        @DecimalMin("0") BigDecimal creditLimit,
        @DecimalMin("0") BigDecimal debtInterestRate,
        // D7: an interest-free period is always an explicit choice — never a silent 30.
        @NotNull @Min(0) Integer debtInterestGraceDays,
        String notes,     // nullable; free-form
        Boolean isActive  // null → true on create; patch semantics on update
) {}
