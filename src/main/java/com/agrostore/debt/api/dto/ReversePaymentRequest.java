package com.agrostore.debt.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** DEBT-07: a reversal always carries a reason — it is a correction, not a delete (D4). */
public record ReversePaymentRequest(@NotBlank @Size(max = 200) String reason) {}
