package com.agrostore.notification.persistence;

import com.agrostore.customers.persistence.Customer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * "This customer is currently over this rule's threshold, and has already been reported."
 *
 * <p>The row's existence is the latch. Without it the evaluator would re-send the same
 * warning on every subsequent sale; deleting it when the balance falls back under the
 * threshold is what re-arms the rule for the next crossing.
 */
@Entity
@Table(name = "debt_alert_states")
public class DebtAlertState {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_id", nullable = false)
    private DebtAlertRule rule;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "triggered_at", nullable = false)
    private LocalDateTime triggeredAt;

    @Column(name = "triggered_balance", nullable = false)
    private BigDecimal triggeredBalance;

    @Column(name = "threshold_at_trigger", nullable = false)
    private BigDecimal thresholdAtTrigger;

    @Column(name = "reported_in_digest", nullable = false)
    private boolean reportedInDigest;

    protected DebtAlertState() {
    }

    public DebtAlertState(DebtAlertRule rule, Customer customer, BigDecimal triggeredBalance,
                          BigDecimal thresholdAtTrigger, LocalDateTime triggeredAt) {
        this.rule = rule;
        this.customer = customer;
        this.triggeredBalance = triggeredBalance;
        this.thresholdAtTrigger = thresholdAtTrigger;
        this.triggeredAt = triggeredAt;
        this.reportedInDigest = false;
    }

    public void markReportedInDigest() {
        this.reportedInDigest = true;
    }

    public Long getId() {
        return id;
    }

    public DebtAlertRule getRule() {
        return rule;
    }

    public Customer getCustomer() {
        return customer;
    }

    public LocalDateTime getTriggeredAt() {
        return triggeredAt;
    }

    public BigDecimal getTriggeredBalance() {
        return triggeredBalance;
    }

    public BigDecimal getThresholdAtTrigger() {
        return thresholdAtTrigger;
    }

    public boolean isReportedInDigest() {
        return reportedInDigest;
    }
}
