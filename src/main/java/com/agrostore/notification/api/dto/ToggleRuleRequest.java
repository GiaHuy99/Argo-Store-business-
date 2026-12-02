package com.agrostore.notification.api.dto;

import jakarta.validation.constraints.NotNull;

/** The on/off switch on its own, so flipping a rule needs no full body. */
public record ToggleRuleRequest(@NotNull Boolean enabled) {
}
