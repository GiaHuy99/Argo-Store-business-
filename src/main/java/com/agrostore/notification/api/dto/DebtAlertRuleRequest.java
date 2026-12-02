package com.agrostore.notification.api.dto;

import com.agrostore.notification.persistence.DebtAlertRuleType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Create/update body for a debt alert rule.
 *
 * @param thresholdAmount  required for {@code ABSOLUTE_AMOUNT}, rejected otherwise
 * @param thresholdPercent {@code CREDIT_LIMIT} only; null means the full limit
 */
public record DebtAlertRuleRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull DebtAlertRuleType ruleType,
        @DecimalMin("1") @Digits(integer = 12, fraction = 2) BigDecimal thresholdAmount,
        @Min(1) @Max(100) Integer thresholdPercent,
        boolean enabled) {

    /** Mirrors chk_dar_amount so a bad body is a 400, not a constraint violation at flush. */
    public boolean isCoherent() {
        return ruleType != DebtAlertRuleType.ABSOLUTE_AMOUNT || thresholdAmount != null;
    }
}
