package com.agrostore.notification.api.dto;

import com.agrostore.notification.persistence.DebtAlertRule;
import com.agrostore.notification.persistence.DebtAlertRuleType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record DebtAlertRuleResponse(
        Long id,
        String name,
        DebtAlertRuleType ruleType,
        BigDecimal thresholdAmount,
        Integer thresholdPercent,
        boolean enabled,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static DebtAlertRuleResponse from(DebtAlertRule rule) {
        return new DebtAlertRuleResponse(rule.getId(), rule.getName(), rule.getRuleType(),
                rule.getThresholdAmount(), rule.getThresholdPercent(), rule.isEnabled(),
                rule.getCreatedAt(), rule.getUpdatedAt());
    }
}
