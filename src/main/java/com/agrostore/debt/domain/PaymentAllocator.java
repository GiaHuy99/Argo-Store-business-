package com.agrostore.debt.domain;

import com.agrostore.debt.exception.PaymentExceedsDebtException;
import com.agrostore.debt.persistence.CustomerDebt;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DEBT-03 allocation. Pure logic: two passes, never interleaved (D10).
 *
 * <p>Pass 1 pays the {@code interest_remaining} of every open debt in FIFO order
 * ({@code due_date ASC, id ASC}); pass 2 pays the {@code principal_remaining} of the same
 * debts in the same order. No rounding happens here — every input is already scale 2,
 * so every output is.
 *
 * <p>A remainder becomes store credit when {@code allowPrepayment} is set; otherwise it is
 * rejected with {@link PaymentExceedsDebtException}, which is the only guard against a
 * mistyped amount (15,000,000 for 1,500,000).
 */
public final class PaymentAllocator {

    public record Allocation(Long debtId, BigDecimal interestPaid, BigDecimal principalPaid) {

        public BigDecimal total() {
            return Money.of(interestPaid.add(principalPaid));
        }
    }

    public record AllocationResult(List<Allocation> allocations, BigDecimal interestPaid,
                                   BigDecimal principalPaid, BigDecimal prepaid) {

        public BigDecimal total() {
            return Money.of(interestPaid.add(principalPaid).add(prepaid));
        }
    }

    public AllocationResult allocate(List<CustomerDebt> openDebtsFifo, BigDecimal amount,
                                     boolean allowPrepayment) {
        BigDecimal remaining = Money.of(amount);
        if (!Money.isPositive(remaining)) {
            throw new IllegalArgumentException("A payment must be positive: " + remaining.toPlainString());
        }
        List<CustomerDebt> fifo = sortFifo(openDebtsFifo);

        Map<Long, BigDecimal[]> paid = new LinkedHashMap<>();
        remaining = runPass(fifo, remaining, paid, true);     // pass 1: interest only
        remaining = runPass(fifo, remaining, paid, false);    // pass 2: principal only

        if (Money.isPositive(remaining) && !allowPrepayment) {
            BigDecimal balance = Money.of(Money.of(amount).subtract(remaining));
            throw new PaymentExceedsDebtException(Money.of(amount), balance, remaining);
        }

        // Emitted in FIFO order, one row per debt actually touched (uq_alloc + chk_alloc_amounts).
        List<Allocation> allocations = new ArrayList<>();
        BigDecimal interestTotal = Money.ZERO;
        BigDecimal principalTotal = Money.ZERO;
        for (CustomerDebt debt : fifo) {
            BigDecimal[] split = paid.get(debt.getId());
            if (split == null) {
                continue;
            }
            allocations.add(new Allocation(debt.getId(), split[0], split[1]));
            interestTotal = Money.of(interestTotal.add(split[0]));
            principalTotal = Money.of(principalTotal.add(split[1]));
        }
        return new AllocationResult(List.copyOf(allocations), interestTotal, principalTotal,
                Money.of(remaining));
    }

    /** FIFO order = the order a payment will hit the debts: {@code due_date ASC, id ASC}. */
    private static List<CustomerDebt> sortFifo(List<CustomerDebt> debts) {
        if (debts == null || debts.isEmpty()) {
            return List.of();
        }
        List<CustomerDebt> sorted = new ArrayList<>(debts);
        sorted.sort(Comparator.comparing(CustomerDebt::getDueDate)
                .thenComparing(d -> d.getId() == null ? Long.MAX_VALUE : d.getId()));
        return sorted;
    }

    private static BigDecimal runPass(List<CustomerDebt> fifo, BigDecimal remaining,
                                      Map<Long, BigDecimal[]> paid, boolean interestPass) {
        BigDecimal left = remaining;
        for (CustomerDebt debt : fifo) {
            if (!Money.isPositive(left)) {
                break;
            }
            BigDecimal owed = interestPass ? debt.getInterestRemaining() : debt.getPrincipalRemaining();
            BigDecimal take = Money.min(left, owed);
            if (!Money.isPositive(take)) {
                continue;
            }
            BigDecimal[] split = paid.computeIfAbsent(debt.getId(),
                    k -> new BigDecimal[] {Money.ZERO, Money.ZERO});
            int slot = interestPass ? 0 : 1;
            split[slot] = Money.of(split[slot].add(take));
            left = Money.of(left.subtract(take));
        }
        return left;
    }
}
