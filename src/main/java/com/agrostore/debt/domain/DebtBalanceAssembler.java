package com.agrostore.debt.domain;

import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Projects debts (plus the prepaid cache) into the DEBT-04 summary, and compares that
 * projection with the cached {@code customers} columns for {@code GET /debt/reconcile} (D5).
 * Pure logic: no Spring, no queries.
 */
public final class DebtBalanceAssembler {

    /**
     * @param balance      {@code principal + interest - storeCredit}, clamped at zero —
     *                     store credit is never shown as a negative balance (D6, §F)
     * @param overdueSince the due date of the oldest overdue debt, or {@code null}
     */
    public record DebtProjection(BigDecimal principal, BigDecimal interest, BigDecimal storeCredit,
                                 BigDecimal balance, BigDecimal overdueAmount, long daysOverdue,
                                 LocalDate oldestUnpaidDate, LocalDate overdueSince,
                                 BigDecimal creditLimit, BigDecimal remainingCredit,
                                 int openDebtCount) {
    }

    /** One customer's cached columns against the live projection. Read-only: never repairs (D5). */
    public record BalanceComparison(Long customerId,
                                    BigDecimal cachedPrincipal, BigDecimal cachedInterest,
                                    BigDecimal cachedPrepaid, BigDecimal cachedBalance,
                                    BigDecimal projectedPrincipal, BigDecimal projectedInterest,
                                    BigDecimal projectedBalance, List<String> problems) {

        public boolean diverged() {
            return !problems.isEmpty();
        }
    }

    public DebtProjection project(List<CustomerDebt> debts, BigDecimal storeCredit,
                                  BigDecimal creditLimit, LocalDate today) {
        BigDecimal principal = Money.ZERO;
        BigDecimal interest = Money.ZERO;
        BigDecimal overdueAmount = Money.ZERO;
        long daysOverdue = 0;
        LocalDate oldestUnpaidDate = null;
        LocalDate overdueSince = null;
        int openDebtCount = 0;

        for (CustomerDebt debt : nullSafe(debts)) {
            if (debt.getStatus() != DebtStatus.OPEN) {
                continue;
            }
            principal = Money.of(principal.add(debt.getPrincipalRemaining()));
            interest = Money.of(interest.add(debt.getInterestRemaining()));
            if (!Money.isPositive(debt.outstanding())) {
                continue;
            }
            openDebtCount++;
            if (oldestUnpaidDate == null || debt.getOpenedOn().isBefore(oldestUnpaidDate)) {
                oldestUnpaidDate = debt.getOpenedOn();
            }
            if (debt.isOverdueOn(today)) {
                overdueAmount = Money.of(overdueAmount.add(debt.outstanding()));
                daysOverdue = Math.max(daysOverdue, debt.daysOverdueOn(today));
                if (overdueSince == null || debt.getDueDate().isBefore(overdueSince)) {
                    overdueSince = debt.getDueDate();
                }
            }
        }

        BigDecimal credit = Money.of(storeCredit);
        BigDecimal limit = Money.of(creditLimit);
        BigDecimal balance = clampAtZero(principal.add(interest).subtract(credit));
        BigDecimal remainingCredit = clampAtZero(limit.subtract(balance));
        return new DebtProjection(principal, interest, credit, balance, overdueAmount, daysOverdue,
                oldestUnpaidDate, overdueSince, limit, remainingCredit, openDebtCount);
    }

    /**
     * Every invariant of D5/D6/§D that {@code /debt/reconcile} reports. The caches must equal
     * the projection of {@code customer_debts}; nothing here writes or repairs.
     */
    public BalanceComparison compare(Long customerId, BigDecimal cachedPrincipal,
                                     BigDecimal cachedInterest, BigDecimal cachedPrepaid,
                                     List<CustomerDebt> debts) {
        DebtProjection projected = project(debts, cachedPrepaid, Money.ZERO, LocalDate.MIN);
        BigDecimal principal = Money.of(cachedPrincipal);
        BigDecimal interest = Money.of(cachedInterest);
        BigDecimal prepaid = Money.of(cachedPrepaid);

        List<String> problems = new ArrayList<>();
        if (principal.compareTo(projected.principal()) != 0) {
            problems.add("debt_principal cached=" + principal.toPlainString()
                    + " projected=" + projected.principal().toPlainString());
        }
        if (interest.compareTo(projected.interest()) != 0) {
            problems.add("debt_interest cached=" + interest.toPlainString()
                    + " projected=" + projected.interest().toPlainString());
        }
        if (Money.isNegative(principal) || Money.isNegative(interest) || Money.isNegative(prepaid)) {
            problems.add("a cached debt column is negative (D6)");
        }
        if (Money.isPositive(prepaid)
                && (Money.isPositive(projected.principal()) || Money.isPositive(projected.interest()))) {
            problems.add("debt_prepaid=" + prepaid.toPlainString()
                    + " while the customer still owes money (D6)");
        }
        BigDecimal cachedBalance = clampAtZero(principal.add(interest).subtract(prepaid));
        return new BalanceComparison(customerId, principal, interest, prepaid, cachedBalance,
                projected.principal(), projected.interest(), projected.balance(),
                List.copyOf(problems));
    }

    private static BigDecimal clampAtZero(BigDecimal value) {
        BigDecimal rounded = Money.of(value);
        return Money.isNegative(rounded) ? Money.ZERO : rounded;
    }

    private static List<CustomerDebt> nullSafe(List<CustomerDebt> debts) {
        return debts == null ? List.of() : debts;
    }
}
