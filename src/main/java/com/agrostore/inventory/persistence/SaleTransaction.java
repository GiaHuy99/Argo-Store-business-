package com.agrostore.inventory.persistence;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.persistence.PaymentMethod;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
@Table(name = "sale_transactions")
public class SaleTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_ref", nullable = false, unique = true, length = 50)
    private String transactionRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private SaleStatus status = SaleStatus.CONFIRMED;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "total_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalCost;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // ── DEBT-01: who bought and how much was actually received ─────────────────

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @Column(name = "amount_paid", nullable = false, precision = 12, scale = 2)
    private BigDecimal amountPaid = BigDecimal.ZERO;

    /** Store credit spent on this sale (D17). */
    @Column(name = "prepaid_applied", nullable = false, precision = 12, scale = 2)
    private BigDecimal prepaidApplied = BigDecimal.ZERO;

    @Column(name = "debt_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal debtAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20)
    private PaymentMethod paymentMethod;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "credit_override_reason", length = 200)
    private String creditOverrideReason;

    @OneToMany(mappedBy = "sale", cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    private List<SaleLineItem> lineItems = new ArrayList<>();

    protected SaleTransaction() {
    }

    public SaleTransaction(String transactionRef, BigDecimal totalAmount, BigDecimal totalCost) {
        this.transactionRef = transactionRef;
        this.totalAmount = totalAmount;
        this.totalCost = totalCost;
        this.status = SaleStatus.CONFIRMED;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    // ── Intention-revealing mutation methods ───────────────────────────────────

    public void addLineItem(SaleLineItem item) {
        this.lineItems.add(item);
    }

    /** Totals are known only after all lines are priced (rounded line subtotals summed, BR-6). */
    public void setTotals(java.math.BigDecimal totalAmount, java.math.BigDecimal totalCost) {
        this.totalAmount = totalAmount;
        this.totalCost = totalCost;
    }

    /**
     * DEBT-01: records who bought and how the sale was settled. Called from the sale
     * service after {@link #setTotals}, because {@code debtAmount} is derived from the
     * totals (D16): {@code total = prepaidApplied + amountPaid + debtAmount}.
     */
    public void settle(Customer customer, BigDecimal amountPaid, BigDecimal prepaidApplied,
                       BigDecimal debtAmount, PaymentMethod paymentMethod, LocalDate dueDate,
                       String creditOverrideReason) {
        this.customer = customer;
        this.amountPaid = amountPaid;
        this.prepaidApplied = prepaidApplied;
        this.debtAmount = debtAmount;
        this.paymentMethod = paymentMethod;
        this.dueDate = dueDate;
        this.creditOverrideReason = creditOverrideReason;
    }

    public void markPartiallyReturned() {
        this.status = SaleStatus.PARTIALLY_RETURNED;
    }

    public void markFullyReturned() {
        this.status = SaleStatus.FULLY_RETURNED;
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    public SaleStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public List<SaleLineItem> getLineItems() {
        return Collections.unmodifiableList(lineItems);
    }

    public Customer getCustomer() {
        return customer;
    }

    public BigDecimal getAmountPaid() {
        return amountPaid;
    }

    public BigDecimal getPrepaidApplied() {
        return prepaidApplied;
    }

    public BigDecimal getDebtAmount() {
        return debtAmount;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public String getCreditOverrideReason() {
        return creditOverrideReason;
    }
}
