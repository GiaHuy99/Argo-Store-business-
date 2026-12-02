package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DEBT-03 (contracts §F). {@code allowPrepayment} defaults to false on purpose (D10): it is
 * the only guard against a mistyped amount, so the POS must confirm the surplus explicitly.
 *
 * @param paidOn {@code null} = today
 * @param method {@code null} = {@code CASH}
 */
public record CreatePaymentRequest(
        @NotNull Long customerId,
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @PastOrPresent LocalDate paidOn,
        PaymentMethod method,
        @Size(max = 500) String note,
        Boolean allowPrepayment
) {

    public boolean allowsPrepayment() {
        return Boolean.TRUE.equals(allowPrepayment);
    }
}
