package com.agrostore.expenses.persistence;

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

/**
 * FIN-10: one free-form operating-expense line of a month ("Tiền thuê mặt bằng", 4 000 000).
 *
 * <p>Owned entirely by its {@link MonthlyOperatingExpense}: it is created, re-labelled and
 * removed through the parent's intention-revealing methods, never on its own, which is why
 * there is no repository for it and no public setter here. {@code sort_order} is assigned by
 * the parent from the request list's index so the owner's row order survives a reload.
 */
@Entity
@Table(name = "monthly_expense_lines")
public class MonthlyExpenseLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "expense_id", nullable = false)
    private MonthlyOperatingExpense expense;

    @Column(nullable = false, length = 100)
    private String label;

    /** VND, {@code >= 0} (mirrors {@code chk_mel_amount}). */
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected MonthlyExpenseLine() {
    }

    MonthlyExpenseLine(MonthlyOperatingExpense expense, String label, BigDecimal amount, int sortOrder) {
        this.expense = expense;
        this.label = label;
        this.amount = amount;
        this.sortOrder = sortOrder;
    }

    public Long getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
