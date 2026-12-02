package com.agrostore.debt.persistence;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One money event in the append-only audit trail (DEBT-02, D4). Constructor-only:
 * there are no setters and no code path that UPDATEs or DELETEs a row. Corrections are
 * new entries. {@code amount} is signed (+ increases what the customer owes) and the
 * three deltas split it so FIN-03 can be answered by aggregation alone.
 */
@Entity
@Table(name = "customer_debt_ledger")
public class DebtLedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "debt_id", updatable = false)
    private CustomerDebt debt;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, updatable = false, length = 20)
    private DebtEntryType entryType;

    @Column(name = "amount", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal balanceAfter;

    @Column(name = "principal_delta", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal principalDelta = Money.ZERO;

    @Column(name = "interest_delta", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal interestDelta = Money.ZERO;

    @Column(name = "prepaid_delta", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal prepaidDelta = Money.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "ref_type", updatable = false, length = 20)
    private DebtRefType refType;

    @Column(name = "ref_id", updatable = false)
    private Long refId;

    @Column(name = "rate_applied", updatable = false, precision = 5, scale = 2)
    private BigDecimal rateApplied;

    @Column(name = "days_accrued", updatable = false)
    private Integer daysAccrued;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private LocalDateTime occurredAt;

    @Column(name = "note", updatable = false, length = 500)
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** HIGH-S4: the authenticated principal that caused this event. Written once, like every column here. */
    @Column(name = "created_by", nullable = false, updatable = false, length = 50)
    private String createdBy;

    protected DebtLedgerEntry() {
    }

    public DebtLedgerEntry(Customer customer, CustomerDebt debt, DebtEntryType entryType,
                           BigDecimal amount, BigDecimal balanceAfter,
                           BigDecimal principalDelta, BigDecimal interestDelta, BigDecimal prepaidDelta,
                           DebtRefType refType, Long refId,
                           BigDecimal rateApplied, Integer daysAccrued,
                           LocalDateTime occurredAt, String note, String createdBy) {
        this.customer = customer;
        this.debt = debt;
        this.entryType = entryType;
        this.amount = Money.of(amount);
        this.balanceAfter = Money.of(balanceAfter);
        this.principalDelta = Money.of(principalDelta);
        this.interestDelta = Money.of(interestDelta);
        this.prepaidDelta = Money.of(prepaidDelta);
        this.refType = refType;
        this.refId = refId;
        this.rateApplied = rateApplied;
        this.daysAccrued = daysAccrued;
        this.occurredAt = occurredAt;
        this.note = note;
        this.createdBy = createdBy == null || createdBy.isBlank() ? "system" : createdBy;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    // ── Getters only ───────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public Customer getCustomer() {
        return customer;
    }

    public CustomerDebt getDebt() {
        return debt;
    }

    public DebtEntryType getEntryType() {
        return entryType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public BigDecimal getPrincipalDelta() {
        return principalDelta;
    }

    public BigDecimal getInterestDelta() {
        return interestDelta;
    }

    public BigDecimal getPrepaidDelta() {
        return prepaidDelta;
    }

    public DebtRefType getRefType() {
        return refType;
    }

    public Long getRefId() {
        return refId;
    }

    public BigDecimal getRateApplied() {
        return rateApplied;
    }

    public Integer getDaysAccrued() {
        return daysAccrued;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }

    public String getNote() {
        return note;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }
}
