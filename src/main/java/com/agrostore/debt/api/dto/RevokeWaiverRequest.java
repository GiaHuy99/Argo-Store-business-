package com.agrostore.debt.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** DEBT-13: {@code POST /api/v1/debt/interest-waivers/{id}/revoke}. Forward-only (D19). */
public record RevokeWaiverRequest(@NotBlank @Size(max = 500) String reason) {
}
