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
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A date-range interest waiver (DEBT-13, D19): never a flag and never an edit of history.
 * Revoking is forward-only; days already waived stay waived.
 */
@Entity
@Table(name = "debt_interest_waivers")
public class InterestWaiver {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 20)
    private WaiverScope scope;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "debt_id")
    private CustomerDebt debt;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "to_date", nullable = false)
    private LocalDate toDate;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "interest_forgone", nullable = false, precision = 14, scale = 2)
    private BigDecimal interestForgone = Money.ZERO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "write_off_id")
    private DebtLedgerEntry writeOffEntry;

    @Column(name = "revoked_on")
    private LocalDate revokedOn;

    @Column(name = "revoked_reason", length = 500)
    private String revokedReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** HIGH-S4: who granted the waiver, and who later revoked it. */
    @Column(name = "created_by", nullable = false, updatable = false, length = 50)
    private String createdBy;

    @Column(name = "revoked_by", length = 50)
    private String revokedBy;

    protected InterestWaiver() {
    }

    public InterestWaiver(WaiverScope scope, Customer customer, CustomerDebt debt,
                          LocalDate fromDate, LocalDate toDate, String reason, String createdBy) {
        this.scope = scope;
        this.customer = customer;
        this.debt = debt;
        this.fromDate = fromDate;
        this.toDate = toDate;
        this.reason = reason;
        this.interestForgone = Money.ZERO;
        this.createdBy = createdBy == null || createdBy.isBlank() ? "system" : createdBy;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    // ── Intention-revealing mutation ───────────────────────────────────────────

    /** The accrual job adds what it skipped; no ledger entry, because no balance moved (D19). */
    public void accumulateForgone(BigDecimal amount) {
        this.interestForgone = Money.of(interestForgone.add(Money.of(amount)));
    }

    /** Links the WRITE_OFF that neutralised interest already charged inside a backdated window. */
    public void linkWriteOff(DebtLedgerEntry entry) {
        this.writeOffEntry = entry;
    }

    /** Forward-only (D19): days before {@code on} stay waived. */
    public void revoke(LocalDate on, String revokeReason, String revokedByActor) {
        this.revokedOn = on;
        this.revokedReason = revokeReason;
        this.revokedBy = revokedByActor == null || revokedByActor.isBlank()
                ? "system" : revokedByActor;
    }

    /** The last day this waiver still waives, honouring a revocation. */
    public LocalDate effectiveToDate() {
        if (revokedOn == null) {
            return toDate;
        }
        LocalDate lastWaived = revokedOn.minusDays(1);
        return lastWaived.isBefore(toDate) ? lastWaived : toDate;
    }

    public boolean covers(LocalDate date) {
        LocalDate end = effectiveToDate();
        return !date.isBefore(fromDate) && !date.isAfter(end);
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public String getRevokedBy() {
        return revokedBy;
    }

    public WaiverScope getScope() {
        return scope;
    }

    public Customer getCustomer() {
        return customer;
    }

    public CustomerDebt getDebt() {
        return debt;
    }

    public LocalDate getFromDate() {
        return fromDate;
    }

    public LocalDate getToDate() {
        return toDate;
    }

    public String getReason() {
        return reason;
    }

    public BigDecimal getInterestForgone() {
        return interestForgone;
    }

    public DebtLedgerEntry getWriteOffEntry() {
        return writeOffEntry;
    }

    public LocalDate getRevokedOn() {
        return revokedOn;
    }

    public String getRevokedReason() {
        return revokedReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
