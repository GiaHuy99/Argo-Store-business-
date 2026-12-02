package com.agrostore.debt.persistence;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.exception.DebtLedgerInvariantException;
import com.agrostore.inventory.persistence.SaleTransaction;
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
import java.time.temporal.ChronoUnit;

/**
 * Live outstanding state of one origin document (D2, D3): a credit sale or an opening
 * balance. Mutated only through intention-revealing methods; every amount is scale 2.
 */
@Entity
@Table(name = "customer_debts")
public class CustomerDebt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin_type", nullable = false, length = 20)
    private DebtOriginType originType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "origin_sale_id", unique = true)
    private SaleTransaction originSale;

    @Column(name = "principal_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal principalAmount;

    @Column(name = "principal_remaining", nullable = false, precision = 14, scale = 2)
    private BigDecimal principalRemaining;

    @Column(name = "interest_accrued", nullable = false, precision = 14, scale = 2)
    private BigDecimal interestAccrued = Money.ZERO;

    @Column(name = "interest_remaining", nullable = false, precision = 14, scale = 2)
    private BigDecimal interestRemaining = Money.ZERO;

    @Column(name = "opened_on", nullable = false)
    private LocalDate openedOn;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "grace_days_granted", nullable = false)
    private int graceDaysGranted;

    @Column(name = "last_accrual_date")
    private LocalDate lastAccrualDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DebtStatus status = DebtStatus.OPEN;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected CustomerDebt() {
    }

    public CustomerDebt(Customer customer, DebtOriginType originType, SaleTransaction originSale,
                        BigDecimal principalAmount, LocalDate openedOn, LocalDate dueDate,
                        int graceDaysGranted) {
        this.customer = customer;
        this.originType = originType;
        this.originSale = originSale;
        this.principalAmount = Money.of(principalAmount);
        this.principalRemaining = this.principalAmount;
        this.interestAccrued = Money.ZERO;
        this.interestRemaining = Money.ZERO;
        this.openedOn = openedOn;
        this.dueDate = dueDate;
        this.graceDaysGranted = graceDaysGranted;
        this.status = DebtStatus.OPEN;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    // ── Intention-revealing mutation (no public setters, D4) ───────────────────

    /** DEBT-06: adds to both interest fields and advances the watermark (D8), even for a zero amount. */
    public void accrueInterest(BigDecimal amount, LocalDate upTo) {
        BigDecimal accrual = Money.of(amount);
        if (Money.isNegative(accrual)) {
            throw new DebtLedgerInvariantException("Interest accrual cannot be negative: debtId=" + id);
        }
        this.interestAccrued = Money.of(interestAccrued.add(accrual));
        this.interestRemaining = Money.of(interestRemaining.add(accrual));
        this.lastAccrualDate = upTo;
    }

    /** Advances the watermark without charging anything (a fully waived run, D19). */
    public void markAccrualUpTo(LocalDate upTo) {
        this.lastAccrualDate = upTo;
    }

    public void applyInterestPayment(BigDecimal amount) {
        this.interestRemaining = subtractOrFail(interestRemaining, amount, "interest_remaining");
        settleIfFullyPaid();
    }

    public void applyPrincipalPayment(BigDecimal amount) {
        this.principalRemaining = subtractOrFail(principalRemaining, amount, "principal_remaining");
        settleIfFullyPaid();
    }

    /** D11: a reversal puts back exactly what the stored allocation took, re-opening a settled debt. */
    public void restore(BigDecimal interest, BigDecimal principal) {
        BigDecimal newInterest = Money.of(interestRemaining.add(Money.of(interest)));
        BigDecimal newPrincipal = Money.of(principalRemaining.add(Money.of(principal)));
        if (newInterest.compareTo(interestAccrued) > 0) {
            throw new DebtLedgerInvariantException(
                    "Restoring more interest than ever accrued: debtId=" + id);
        }
        if (newPrincipal.compareTo(principalAmount) > 0) {
            throw new DebtLedgerInvariantException(
                    "Restoring more principal than originally owed: debtId=" + id);
        }
        this.interestRemaining = newInterest;
        this.principalRemaining = newPrincipal;
        if (status == DebtStatus.SETTLED) {
            this.status = DebtStatus.OPEN;
        }
    }

    /**
     * DEBT-08: a return reduces principal only. Never reads or writes any interest field,
     * and reaching zero principal does not settle a debt that still owes interest (D18).
     */
    public void reduceForReturn(BigDecimal amount) {
        this.principalRemaining = subtractOrFail(principalRemaining, amount, "principal_remaining");
        settleIfFullyPaid();
    }

    /** DEBT-12: the only path that removes interest without money. */
    public void forgiveInterest(BigDecimal amount) {
        this.interestRemaining = subtractOrFail(interestRemaining, amount, "interest_remaining");
        settleIfFullyPaid();
    }

    /** DEBT-12: the only path that removes principal without money. */
    public void forgivePrincipal(BigDecimal amount) {
        this.principalRemaining = subtractOrFail(principalRemaining, amount, "principal_remaining");
        settleIfFullyPaid();
    }

    public void markWrittenOff() {
        this.status = DebtStatus.WRITTEN_OFF;
    }

    // ── Queries ────────────────────────────────────────────────────────────────

    /** D18: settled only when BOTH remainders are zero. */
    public boolean isFullyPaid() {
        return Money.isZero(principalRemaining) && Money.isZero(interestRemaining);
    }

    public BigDecimal outstanding() {
        return Money.of(principalRemaining.add(interestRemaining));
    }

    public boolean isOverdueOn(LocalDate date) {
        return status == DebtStatus.OPEN && Money.isPositive(outstanding()) && date.isAfter(dueDate);
    }

    public long daysOverdueOn(LocalDate date) {
        return isOverdueOn(date) ? ChronoUnit.DAYS.between(dueDate, date) : 0L;
    }

    private void settleIfFullyPaid() {
        if (status == DebtStatus.OPEN && isFullyPaid()) {
            this.status = DebtStatus.SETTLED;
        }
    }

    private BigDecimal subtractOrFail(BigDecimal current, BigDecimal amount, String column) {
        BigDecimal delta = Money.of(amount);
        if (Money.isNegative(delta)) {
            throw new DebtLedgerInvariantException(
                    "Negative amount applied to " + column + ": debtId=" + id);
        }
        BigDecimal result = Money.of(current.subtract(delta));
        if (Money.isNegative(result)) {
            throw new DebtLedgerInvariantException(
                    column + " would go negative: debtId=" + id
                            + " current=" + current.toPlainString() + " applied=" + delta.toPlainString());
        }
        return result;
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public Customer getCustomer() {
        return customer;
    }

    public DebtOriginType getOriginType() {
        return originType;
    }

    public SaleTransaction getOriginSale() {
        return originSale;
    }

    public BigDecimal getPrincipalAmount() {
        return principalAmount;
    }

    public BigDecimal getPrincipalRemaining() {
        return principalRemaining;
    }

    public BigDecimal getInterestAccrued() {
        return interestAccrued;
    }

    public BigDecimal getInterestRemaining() {
        return interestRemaining;
    }

    public LocalDate getOpenedOn() {
        return openedOn;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public int getGraceDaysGranted() {
        return graceDaysGranted;
    }

    public LocalDate getLastAccrualDate() {
        return lastAccrualDate;
    }

    public DebtStatus getStatus() {
        return status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
