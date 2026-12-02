package com.agrostore.expenses.persistence;

import com.agrostore.debt.domain.Money;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * FIN-10: the shop's operating expenses for one calendar month — the figures the profit
 * dashboard subtracts to reach {@code netProfitForMonth}.
 *
 * <p>The calendar month <em>is</em> the identity of the record ({@code uk_moe_period_month}),
 * so the API upserts on {@code PUT /api/v1/expenses/monthly/{periodMonth}} instead of handing
 * out server-assigned ids. Electricity keeps its own column because the owner always records
 * it and the dashboard shows it as its own line; every other cost is a free-form
 * {@link MonthlyExpenseLine}, because the set of "other" costs is open and a fixed column per
 * cost kind would mean a migration per new cost.
 *
 * <p>State changes only through {@link #changeElectricityCost}, {@link #changeNote} and
 * {@link #replaceLines} — there are no setters, so an expense cannot end up with an
 * unrounded amount or a line belonging to another month.
 */
@Entity
@Table(name = "monthly_operating_expenses")
public class MonthlyOperatingExpense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Convert(converter = YearMonthConverter.class)
    // columnDefinition pins CHAR, not VARCHAR: Flyway declares CHAR(7) (fixed-width, so the
    // unique index and the BETWEEN range scan are on a fixed-size key), and with ddl-auto=validate
    // Hibernate would otherwise expect varchar(7) and refuse to start.
    @Column(name = "period_month", nullable = false, length = 7, columnDefinition = "CHAR(7)")
    private YearMonth periodMonth;

    @Column(name = "electricity_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal electricityCost;

    @Column(length = 500)
    private String note;

    /**
     * Ordered by the server-assigned {@code sortOrder}, and fully owned: removing a line from
     * this list deletes the row ({@code orphanRemoval}), matching {@code ON DELETE CASCADE} in
     * {@code V16} so neither side can leave an orphan behind.
     */
    @OneToMany(mappedBy = "expense", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC, id ASC")
    private List<MonthlyExpenseLine> lines = new ArrayList<>();

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime updatedAt;

    protected MonthlyOperatingExpense() {
    }

    public MonthlyOperatingExpense(YearMonth periodMonth, BigDecimal electricityCost, String note) {
        this.periodMonth = Objects.requireNonNull(periodMonth, "periodMonth");
        this.electricityCost = Money.of(electricityCost);
        this.note = normalizeNote(note);
    }

    /** The electricity bill the owner entered for this month; rounded to the stored scale. */
    public void changeElectricityCost(BigDecimal newCost) {
        this.electricityCost = Money.of(newCost);
    }

    public void changeNote(String newNote) {
        this.note = normalizeNote(newNote);
    }

    /**
     * Replaces the whole set of free-form lines, in the given order.
     *
     * <p>Replace rather than merge: the UI edits the month's rows as one list, and a diff by
     * label would silently merge two lines the owner deliberately kept apart ("Xăng xe" twice,
     * two different trips). {@code sortOrder} comes from the list index, so the order shown is
     * the order stored.
     */
    public void replaceLines(List<LineDraft> drafts) {
        lines.clear();
        if (drafts == null) {
            return;
        }
        for (int i = 0; i < drafts.size(); i++) {
            LineDraft draft = drafts.get(i);
            lines.add(new MonthlyExpenseLine(this, draft.label().trim(), Money.of(draft.amount()), i));
        }
    }

    /** Σ of the free-form lines. Computed, never stored — one number, one source of truth. */
    public BigDecimal otherExpenses() {
        return Money.of(lines.stream()
                .map(MonthlyExpenseLine::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** {@code electricityCost + otherExpenses}. Also computed. */
    public BigDecimal totalExpenses() {
        return Money.of(electricityCost.add(otherExpenses()));
    }

    private static String normalizeNote(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public Long getId() {
        return id;
    }

    public YearMonth getPeriodMonth() {
        return periodMonth;
    }

    public BigDecimal getElectricityCost() {
        return electricityCost;
    }

    public String getNote() {
        return note;
    }

    /** Read-only view: lines are added and removed through {@link #replaceLines} only. */
    public List<MonthlyExpenseLine> getLines() {
        return List.copyOf(lines);
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /**
     * What the caller knows about a line before it exists: a label and an amount. Lets the
     * service hand the aggregate a whole list without the API layer (or {@code reports}) ever
     * touching {@link MonthlyExpenseLine}.
     */
    public record LineDraft(String label, BigDecimal amount) {
    }
}
