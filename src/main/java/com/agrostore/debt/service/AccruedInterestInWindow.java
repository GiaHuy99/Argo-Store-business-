package com.agrostore.debt.service;

import com.agrostore.debt.domain.Money;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.InterestWaiver;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * How much of a debt's already-charged interest falls inside a backdated waiver window (D19).
 *
 * <p>The answer is read out of the {@code INTEREST_ACCRUED} entries themselves rather than
 * recomputed, because the ledger is the only record of what was actually charged: the
 * principal and the rate may both have changed since. Each entry covers the days from the
 * previous entry's watermark up to its own ({@code occurred_at}) and states how many of those
 * days it charged, so a day of that entry is worth {@code interest_delta / days_accrued}.
 *
 * <p>Days that some <em>other</em> waiver already covered were never charged, so they are not
 * counted again here — otherwise two waivers could forgive the same dong twice.
 */
final class AccruedInterestInWindow {

    private AccruedInterestInWindow() {
    }

    /**
     * @param accrualEntries the debt's {@code INTEREST_ACCRUED} entries, oldest first
     * @param otherWaivers   waivers that already applied to this debt, excluding the new one
     * @return scale 2, never more than the debt still owes in interest
     */
    static BigDecimal compute(CustomerDebt debt, List<DebtLedgerEntry> accrualEntries,
                              List<InterestWaiver> otherWaivers, LocalDate from, LocalDate to) {
        BigDecimal charged = BigDecimal.ZERO;              // accumulator, scale 10
        LocalDate rangeStart = debt.getDueDate().plusDays(1);
        for (DebtLedgerEntry entry : accrualEntries) {
            LocalDate rangeEnd = entry.getOccurredAt().toLocalDate();
            int chargedDays = entry.getDaysAccrued() == null ? 0 : entry.getDaysAccrued();
            if (chargedDays > 0 && !rangeEnd.isBefore(rangeStart)) {
                long overlap = countChargedDaysInWindow(rangeStart, rangeEnd, from, to, otherWaivers);
                if (overlap > 0) {
                    long days = Math.min(overlap, chargedDays);
                    charged = charged.add(entry.getInterestDelta()
                            .multiply(BigDecimal.valueOf(days))
                            .divide(BigDecimal.valueOf(chargedDays), Money.INTEREST_SCALE,
                                    RoundingMode.HALF_UP));
                }
            }
            if (!rangeEnd.isBefore(rangeStart)) {
                rangeStart = rangeEnd.plusDays(1);
            }
        }
        BigDecimal result = Money.of(charged);
        return result.compareTo(debt.getInterestRemaining()) > 0
                ? debt.getInterestRemaining()
                : result;
    }

    private static long countChargedDaysInWindow(LocalDate rangeStart, LocalDate rangeEnd,
                                                 LocalDate from, LocalDate to,
                                                 List<InterestWaiver> otherWaivers) {
        LocalDate start = rangeStart.isBefore(from) ? from : rangeStart;
        LocalDate end = rangeEnd.isAfter(to) ? to : rangeEnd;
        long days = 0;
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            LocalDate current = day;
            if (otherWaivers.stream().noneMatch(w -> w.covers(current))) {
                days++;
            }
        }
        return days;
    }
}
