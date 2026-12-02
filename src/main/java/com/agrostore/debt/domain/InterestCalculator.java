package com.agrostore.debt.domain;

import com.agrostore.debt.persistence.CustomerDebt;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * DEBT-06 interest accrual. Pure logic: no Spring, no queries, no clock of its own.
 *
 * <p>Rules it encodes:
 * <ul>
 *   <li><b>D7</b> — the grace period is already baked into {@code dueDate} when the debt
 *       is created. It is never added again here.</li>
 *   <li><b>D8</b> — one run accrues {@code (lastAccrualDate, today]} and nothing else, so
 *       running twice in a day charges once and five days of downtime charge five days once.</li>
 *   <li><b>D9</b> — a day's divisor is its own month's real length (28/29/30/31), so the
 *       range is split at calendar-month boundaries and summed; the accumulator runs at
 *       scale 10 and is rounded once per (debt, run).</li>
 *   <li><b>D19</b> — waived days are subtracted per segment, unioned by day.</li>
 *   <li>Interest never compounds: the base is {@code principalRemaining} only.</li>
 * </ul>
 */
public final class InterestCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /**
     * @param interest     what to charge, scale 2, rounded once
     * @param days         days actually charged (waived days excluded)
     * @param waivedAmount what the waivers skipped, scale 2 — the caller adds it to their
     *                     {@code interest_forgone} (D19)
     * @param upTo         the new watermark; the caller advances {@code lastAccrualDate} to it
     *                     in the same transaction even when {@code interest} rounds to zero
     */
    public record AccrualResult(BigDecimal interest, int days, BigDecimal waivedAmount, LocalDate upTo) {

        public boolean accruedNothing() {
            return days == 0 && Money.isZero(interest);
        }
    }

    /**
     * The day the next run starts <em>after</em>: it charges {@code (accrualStart, today]}.
     * Empty when there is nothing to charge — the debt is still inside its grace period
     * (D7: the grace is already baked into {@code dueDate}) or the watermark has already
     * reached {@code today} (D8). Exposed so the accrual service can attribute waived days
     * to the waivers that covered them without duplicating this rule.
     */
    public static Optional<LocalDate> accrualStart(CustomerDebt debt, LocalDate today) {
        LocalDate interestStartsOn = debt.getDueDate();
        if (!today.isAfter(interestStartsOn)) {
            return Optional.empty();
        }
        LocalDate from = debt.getLastAccrualDate() == null
                || debt.getLastAccrualDate().isBefore(interestStartsOn)
                ? interestStartsOn
                : debt.getLastAccrualDate();
        return ChronoUnit.DAYS.between(from, today) <= 0 ? Optional.empty() : Optional.of(from);
    }

    /** Interest for {@code (debt.lastAccrualDate, today]}, or zero when nothing is due. */
    public AccrualResult accrue(CustomerDebt debt, BigDecimal monthlyRatePercent,
                                WaivedDays waived, LocalDate today) {
        WaivedDays waivers = waived == null ? WaivedDays.none() : waived;
        BigDecimal rate = monthlyRatePercent == null ? BigDecimal.ZERO : monthlyRatePercent;

        // 1-3. D7 (grace is already in dueDate) + D8 (the watermark is the whole of idempotency).
        Optional<LocalDate> start = accrualStart(debt, today);
        if (start.isEmpty()) {
            return nothing(today);
        }
        LocalDate from = start.get();

        // 4. D9: walk [from+1 … today] in calendar-month segments.
        BigDecimal interest = BigDecimal.ZERO;
        BigDecimal skipped = BigDecimal.ZERO;
        int daysCharged = 0;
        LocalDate day = from.plusDays(1);
        while (!day.isAfter(today)) {
            LocalDate monthEnd = day.withDayOfMonth(day.lengthOfMonth());
            LocalDate segmentEnd = monthEnd.isBefore(today) ? monthEnd : today;
            long segmentDays = ChronoUnit.DAYS.between(day, segmentEnd) + 1;
            long waivedDays = waivers.countIn(day, segmentEnd);
            long chargeableDays = segmentDays - waivedDays;

            BigDecimal monthlyAmount = debt.getPrincipalRemaining().multiply(monthlyRate(rate));
            int monthLength = day.lengthOfMonth();
            if (chargeableDays > 0) {
                interest = interest.add(share(monthlyAmount, chargeableDays, monthLength));
                daysCharged += (int) chargeableDays;
            }
            if (waivedDays > 0) {
                skipped = skipped.add(share(monthlyAmount, waivedDays, monthLength));
            }
            day = segmentEnd.plusDays(1);   // always advances
        }

        // 5-6. Rounded once per (debt, run); the caller advances the watermark to upTo.
        return new AccrualResult(Money.of(interest), daysCharged, Money.of(skipped), today);
    }

    private static BigDecimal monthlyRate(BigDecimal monthlyRatePercent) {
        return monthlyRatePercent.divide(HUNDRED, Money.INTEREST_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * {@code days} of a month worth {@code monthlyAmount}, divided by that month's real
     * length (D9). The single division happens after multiplying by the day count — the
     * daily rate is never materialised — so a whole calendar month is <em>exactly</em> the
     * monthly rate and a full year exactly 12 x it, which is the consequence D9 requires.
     * Dividing first would leave a one-dong residue per month.
     */
    private static BigDecimal share(BigDecimal monthlyAmount, long days, int monthLength) {
        return monthlyAmount.multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(monthLength), Money.INTEREST_SCALE, RoundingMode.HALF_UP);
    }

    private static AccrualResult nothing(LocalDate today) {
        return new AccrualResult(Money.ZERO, 0, Money.ZERO, today);
    }
}
