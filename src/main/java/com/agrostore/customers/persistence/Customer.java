package com.agrostore.customers.persistence;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "customers")
public class Customer {

    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "home_address")
    private String homeAddress;

    @Column(name = "credit_limit", precision = 12, scale = 2)
    private BigDecimal creditLimit;

    @Column(name = "debt_interest_rate", precision = 5, scale = 2)
    private BigDecimal debtInterestRate;

    @Column(name = "debt_interest_grace_days")
    private Integer debtInterestGraceDays;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "notes")
    private String notes;

    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;

    // ── Debt balance caches (D5, D6) ───────────────────────────────────────────
    // Maintained only by the debt module, in the same transaction as the ledger.
    // Never read to make a decision inside a write — read customer_debts under lock.

    @Column(name = "debt_principal", nullable = false, precision = 14, scale = 2)
    private BigDecimal debtPrincipal = ZERO_MONEY;

    @Column(name = "debt_interest", nullable = false, precision = 14, scale = 2)
    private BigDecimal debtInterest = ZERO_MONEY;

    /** Store credit: a surplus payment held as credit, never as a negative balance (D6). */
    @Column(name = "debt_prepaid", nullable = false, precision = 14, scale = 2)
    private BigDecimal debtPrepaid = ZERO_MONEY;

    @Column(name = "overdue_since")
    private LocalDate overdueSince;

    protected Customer() {
    }

    public Customer(String fullName, String phone, String homeAddress,
                    BigDecimal creditLimit, BigDecimal debtInterestRate, Integer debtInterestGraceDays,
                    String notes, Boolean isActive) {
        this.fullName = fullName;
        this.phone = phone;
        this.homeAddress = homeAddress;
        this.creditLimit = creditLimit != null ? creditLimit : BigDecimal.ZERO;
        this.debtInterestRate = debtInterestRate != null ? debtInterestRate : BigDecimal.ZERO;
        // D7: an interest-free period is an explicit choice, never a silent default.
        this.debtInterestGraceDays = debtInterestGraceDays;
        this.notes = notes;
        this.isActive = isActive != null ? isActive : true;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    public void update(String fullName, String phone, String homeAddress,
                       BigDecimal creditLimit, BigDecimal debtInterestRate, Integer debtInterestGraceDays,
                       String notes, Boolean isActive) {
        this.fullName = fullName;
        this.phone = phone;
        this.homeAddress = homeAddress;
        if (creditLimit != null) {
            this.creditLimit = creditLimit;
        }
        if (debtInterestRate != null) {
            this.debtInterestRate = debtInterestRate;
        }
        if (debtInterestGraceDays != null) {
            this.debtInterestGraceDays = debtInterestGraceDays;
        }
        this.notes = notes;
        if (isActive != null) {
            this.isActive = isActive;
        }
    }

    // ── Debt cache mutation (D5) — only the debt module calls these ───────────

    /**
     * Applies one ledger entry's deltas to the caches. Every column stays &gt;= 0; the
     * caller ({@code DebtLedgerServiceImpl}) validates first and raises
     * {@code DebtLedgerInvariantException}, so this is the last line of defence.
     */
    public void applyLedgerDelta(BigDecimal principalDelta, BigDecimal interestDelta,
                                 BigDecimal prepaidDelta) {
        recomputeCaches(debtPrincipal.add(nz(principalDelta)),
                debtInterest.add(nz(interestDelta)),
                debtPrepaid.add(nz(prepaidDelta)));
    }

    /** Sets the caches to a freshly computed projection of {@code customer_debts} (D5). */
    public void recomputeCaches(BigDecimal principal, BigDecimal interest, BigDecimal prepaid) {
        BigDecimal p = money(principal);
        BigDecimal i = money(interest);
        BigDecimal pre = money(prepaid);
        if (p.signum() < 0 || i.signum() < 0 || pre.signum() < 0) {
            throw new IllegalStateException("Debt cache would go negative for customer id=" + id
                    + ": principal=" + p + " interest=" + i + " prepaid=" + pre);
        }
        this.debtPrincipal = p;
        this.debtInterest = i;
        this.debtPrepaid = pre;
    }

    /** {@code null} clears it — the customer has nothing overdue any more. */
    public void updateOverdueSince(LocalDate oldestOverdueDueDate) {
        this.overdueSince = oldestOverdueDueDate;
    }

    /** {@code balance = debt_principal + debt_interest - debt_prepaid} (D6). */
    public BigDecimal debtBalance() {
        return money(debtPrincipal.add(debtInterest).subtract(debtPrepaid));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? ZERO_MONEY : v;
    }

    private static BigDecimal money(BigDecimal v) {
        return nz(v).setScale(2, RoundingMode.HALF_UP);
    }

    public Long getId() {
        return id;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhone() {
        return phone;
    }

    public String getHomeAddress() {
        return homeAddress;
    }

    public BigDecimal getCreditLimit() {
        return creditLimit;
    }

    public BigDecimal getDebtInterestRate() {
        return debtInterestRate;
    }

    public Integer getDebtInterestGraceDays() {
        return debtInterestGraceDays;
    }

    /**
     * Grace days for a new debt. D7: never 30 by default — an unset value means no
     * interest-free period at all, so interest runs from the day after the sale.
     */
    public int graceDaysForNewDebt() {
        return debtInterestGraceDays == null ? 0 : debtInterestGraceDays;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getNotes() {
        return notes;
    }

    public boolean isActive() {
        return isActive;
    }

    public BigDecimal getDebtPrincipal() {
        return debtPrincipal;
    }

    public BigDecimal getDebtInterest() {
        return debtInterest;
    }

    public BigDecimal getDebtPrepaid() {
        return debtPrepaid;
    }

    public LocalDate getOverdueSince() {
        return overdueSince;
    }
}
