package com.agrostore.debt.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DEBT-09: debt the customer already owed when the shop started using the system. The
 * interest clock starts at {@code openedOn}, the date the operator entered, not at today.
 *
 * @param dueDate {@code null} = {@code openedOn} + the customer's grace days (D7)
 */
public record OpeningBalanceRequest(
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull @PastOrPresent LocalDate openedOn,
        LocalDate dueDate,
        @Size(max = 500) String note
) {}
