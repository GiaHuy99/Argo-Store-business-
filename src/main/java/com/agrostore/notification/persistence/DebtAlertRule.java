package com.agrostore.notification.persistence;

import com.agrostore.debt.domain.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * NOTIF-01/02: one configurable "tell me when a customer owes this much" rule.
 *
 * <p>Rules are rows rather than properties because a shop changes them often and from the
 * web UI — a threshold in {@code application.properties} would need a redeploy, and there is
 * no sensible fixed number of them ({@code m} rules may be active at once).
 */
@Entity
@Table(name = "debt_alert_rules")
public class DebtAlertRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false, length = 20)
    private DebtAlertRuleType ruleType;

    /** VND, {@code ABSOLUTE_AMOUNT} only; null for a {@code CREDIT_LIMIT} rule. */
    @Column(name = "threshold_amount")
    private BigDecimal thresholdAmount;

    /** 1–100, {@code CREDIT_LIMIT} only. Null means the full limit (100%). */
    @Column(name = "threshold_percent")
    private Integer thresholdPercent;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime updatedAt;

    protected DebtAlertRule() {
    }

    public DebtAlertRule(String name, DebtAlertRuleType ruleType, BigDecimal thresholdAmount,
                         Integer thresholdPercent, boolean enabled) {
        this.name = name;
        this.ruleType = ruleType;
        this.enabled = enabled;
        applyThresholds(ruleType, thresholdAmount, thresholdPercent);
    }

    public void update(String name, DebtAlertRuleType ruleType, BigDecimal thresholdAmount,
                       Integer thresholdPercent, boolean enabled) {
        this.name = name;
        this.ruleType = ruleType;
        this.enabled = enabled;
        applyThresholds(ruleType, thresholdAmount, thresholdPercent);
    }

    /** The on/off switch the UI toggles, without touching the thresholds. */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    private void applyThresholds(DebtAlertRuleType type, BigDecimal amount, Integer percent) {
        // Mirrors chk_dar_amount: the column that does not apply to this type is cleared rather
        // than kept, so a rule switched from one type to the other cannot carry a stale number.
        if (type == DebtAlertRuleType.ABSOLUTE_AMOUNT) {
            this.thresholdAmount = amount == null ? null : Money.of(amount);
            this.thresholdPercent = null;
        } else {
            this.thresholdAmount = null;
            this.thresholdPercent = percent;
        }
    }

    /**
     * The VND figure this rule fires at for one customer, or {@code null} when it does not
     * apply to them — a {@code CREDIT_LIMIT} rule says nothing about a customer who has no
     * limit configured, exactly as {@code SaleDebtServiceImpl} treats a limit of zero.
     */
    public BigDecimal thresholdFor(BigDecimal customerCreditLimit) {
        if (ruleType == DebtAlertRuleType.ABSOLUTE_AMOUNT) {
            return thresholdAmount;
        }
        if (customerCreditLimit == null || !Money.isPositive(customerCreditLimit)) {
            return null;
        }
        int percent = thresholdPercent == null ? 100 : thresholdPercent;
        return Money.of(customerCreditLimit
                .multiply(BigDecimal.valueOf(percent))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public DebtAlertRuleType getRuleType() {
        return ruleType;
    }

    public BigDecimal getThresholdAmount() {
        return thresholdAmount;
    }

    public Integer getThresholdPercent() {
        return thresholdPercent;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
