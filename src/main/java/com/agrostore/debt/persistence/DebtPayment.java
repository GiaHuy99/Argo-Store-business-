package com.agrostore.debt.persistence;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.exception.DebtLedgerInvariantException;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A payment receipt (DEBT-03) or the reversal of one (DEBT-07, D11). */
@Entity
@Table(name = "debt_payments")
public class DebtPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_ref", nullable = false, unique = true, length = 50)
    private String paymentRef;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "interest_paid", nullable = false, precision = 14, scale = 2)
    private BigDecimal interestPaid = Money.ZERO;

    @Column(name = "principal_paid", nullable = false, precision = 14, scale = 2)
    private BigDecimal principalPaid = Money.ZERO;

    @Column(name = "prepaid_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal prepaidAmount = Money.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 20)
    private PaymentMethod method = PaymentMethod.CASH;

    @Column(name = "paid_on", nullable = false)
    private LocalDate paidOn;

    @Column(name = "is_reversal", nullable = false)
    private boolean isReversal;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reversal_of_id")
    private DebtPayment reversalOf;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reversed_by_id")
    private DebtPayment reversedBy;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** HIGH-S4: the authenticated principal that took this receipt (or reversed it). */
    @Column(name = "created_by", nullable = false, updatable = false, length = 50)
    private String createdBy;

    @OneToMany(mappedBy = "payment", cascade = CascadeType.ALL, fetch = FetchType.LAZY,
            orphanRemoval = false)
    private List<DebtPaymentAllocation> allocations = new ArrayList<>();

    protected DebtPayment() {
    }

    /** A collection: {@code amount = interestPaid + principalPaid + prepaidAmount} (SQL CHECK). */
    public DebtPayment(String paymentRef, Customer customer, BigDecimal amount,
                       BigDecimal interestPaid, BigDecimal principalPaid, BigDecimal prepaidAmount,
                       PaymentMethod method, LocalDate paidOn, String note, String createdBy) {
        this(paymentRef, customer, amount, interestPaid, principalPaid, prepaidAmount,
                method, paidOn, note, false, null, createdBy);
    }

    private DebtPayment(String paymentRef, Customer customer, BigDecimal amount,
                        BigDecimal interestPaid, BigDecimal principalPaid, BigDecimal prepaidAmount,
                        PaymentMethod method, LocalDate paidOn, String note,
                        boolean isReversal, DebtPayment reversalOf, String createdBy) {
        this.paymentRef = paymentRef;
        this.customer = customer;
        this.amount = Money.of(amount);
        this.interestPaid = Money.of(interestPaid);
        this.principalPaid = Money.of(principalPaid);
        this.prepaidAmount = Money.of(prepaidAmount);
        this.method = method == null ? PaymentMethod.CASH : method;
        this.paidOn = paidOn;
        this.note = note;
        this.isReversal = isReversal;
        this.reversalOf = reversalOf;
        this.createdBy = createdBy == null || createdBy.isBlank() ? "system" : createdBy;
        BigDecimal split = Money.of(this.interestPaid.add(this.principalPaid).add(this.prepaidAmount));
        if (split.compareTo(this.amount) != 0) {
            throw new DebtLedgerInvariantException(
                    "Payment split does not sum to the amount: ref=" + paymentRef
                            + " amount=" + this.amount.toPlainString() + " split=" + split.toPlainString());
        }
    }

    /** DEBT-07: the mirror receipt that puts the money back (D11). */
    public static DebtPayment reversalOf(String paymentRef, DebtPayment original,
                                         LocalDate paidOn, String reason, String createdBy) {
        return new DebtPayment(paymentRef, original.getCustomer(), original.getAmount(),
                original.getInterestPaid(), original.getPrincipalPaid(), original.getPrepaidAmount(),
                original.getMethod(), paidOn, reason, true, original, createdBy);
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    // ── Intention-revealing mutation ───────────────────────────────────────────

    public void addAllocation(DebtPaymentAllocation allocation) {
        this.allocations.add(allocation);
    }

    /** A payment can be reversed at most once (D11). */
    public void markReversedBy(DebtPayment reversal) {
        if (this.reversedBy != null) {
            throw new DebtLedgerInvariantException("Payment already reversed: id=" + id);
        }
        this.reversedBy = reversal;
    }

    public boolean isReversed() {
        return reversedBy != null;
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public String getPaymentRef() {
        return paymentRef;
    }

    public Customer getCustomer() {
        return customer;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getInterestPaid() {
        return interestPaid;
    }

    public BigDecimal getPrincipalPaid() {
        return principalPaid;
    }

    public BigDecimal getPrepaidAmount() {
        return prepaidAmount;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public LocalDate getPaidOn() {
        return paidOn;
    }

    public boolean isReversal() {
        return isReversal;
    }

    public DebtPayment getReversalOf() {
        return reversalOf;
    }

    public DebtPayment getReversedBy() {
        return reversedBy;
    }

    public String getNote() {
        return note;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public List<DebtPaymentAllocation> getAllocations() {
        return Collections.unmodifiableList(allocations);
    }
}
