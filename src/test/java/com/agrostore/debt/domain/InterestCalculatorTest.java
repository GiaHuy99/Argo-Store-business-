package com.agrostore.debt.domain;

import com.agrostore.debt.domain.InterestCalculator.AccrualResult;
import com.agrostore.debt.persistence.CustomerDebt;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.agrostore.debt.domain.DebtFixtures.bd;
import static com.agrostore.debt.domain.DebtFixtures.debt;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * DEBT-06 interest maths (contracts §H row "Interest maths"). Every amount below uses a
 * 1,000,000 principal at 2 %/month, so one whole calendar month is exactly 20,000 whatever
 * the month's length (D9).
 */
class InterestCalculatorTest {

    private static final String PRINCIPAL = "1000000.00";
    private static final BigDecimal RATE = bd("2.00");
    private static final BigDecimal MONTHLY = bd("20000.00");

    private final InterestCalculator calculator = new InterestCalculator();

    private AccrualResult accrue(CustomerDebt debt, LocalDate today) {
        return calculator.accrue(debt, RATE, WaivedDays.none(), today);
    }

    @Nested
    @DisplayName("the watermark is the whole of idempotency (D8)")
    class Watermark {

        @Test
        @DisplayName("a debt still inside its grace period accrues nothing")
        void insideGrace() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 2, 10));

            AccrualResult result = accrue(debt, LocalDate.of(2026, 2, 5));

            assertThat(result.interest()).isEqualByComparingTo("0.00");
            assertThat(result.days()).isZero();
            assertThat(result.upTo()).isEqualTo(LocalDate.of(2026, 2, 5));
        }

        @Test
        @DisplayName("the due date itself is still free; the day after is the first charged day")
        void firstDayAfterGrace() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 2, 10));

            assertThat(accrue(debt, LocalDate.of(2026, 2, 10)).interest()).isEqualByComparingTo("0.00");

            AccrualResult result = accrue(debt, LocalDate.of(2026, 2, 11));
            // 0.02 / 28 days of February = 0.0007142857 x 1,000,000
            assertThat(result.interest()).isEqualByComparingTo("714.29");
            assertThat(result.days()).isEqualTo(1);
        }

        @Test
        @DisplayName("running twice on the same day charges once")
        void sameDayRerunIsZero() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 2, 10));
            LocalDate today = LocalDate.of(2026, 2, 15);

            AccrualResult first = accrue(debt, today);
            debt.accrueInterest(first.interest(), first.upTo());

            AccrualResult second = accrue(debt, today);

            assertThat(first.days()).isEqualTo(5);
            assertThat(second.interest()).isEqualByComparingTo("0.00");
            assertThat(second.days()).isZero();
        }

        @Test
        @DisplayName("five days of downtime charge exactly five days, once")
        void catchUpChargesEachDayOnce() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 3, 1));
            debt.accrueInterest(bd("0.00"), LocalDate.of(2026, 3, 5));

            AccrualResult catchUp = accrue(debt, LocalDate.of(2026, 3, 10));
            debt.accrueInterest(catchUp.interest(), catchUp.upTo());
            AccrualResult again = accrue(debt, LocalDate.of(2026, 3, 10));

            assertThat(catchUp.days()).isEqualTo(5);
            assertThat(again.days()).isZero();
            assertThat(again.interest()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("a watermark older than the due date never back-charges the grace period")
        void watermarkBeforeDueDateIsIgnored() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 1),
                    LocalDate.of(2026, 1, 31), 30);
            debt.markAccrualUpTo(LocalDate.of(2026, 1, 1));

            assertThat(accrue(debt, LocalDate.of(2026, 2, 28)).interest())
                    .isEqualByComparingTo(MONTHLY);
        }
    }

    @Nested
    @DisplayName("a day's divisor is its own month's real length (D9)")
    class RealMonthLength {

        @Test
        @DisplayName("one whole February (28 days) is exactly the monthly rate")
        void wholeFebruary() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31));

            AccrualResult result = accrue(debt, LocalDate.of(2026, 2, 28));

            assertThat(result.interest()).isEqualByComparingTo(MONTHLY);
            assertThat(result.days()).isEqualTo(28);
        }

        @Test
        @DisplayName("one whole March (31 days) is exactly the same monthly rate")
        void wholeMarch() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 2, 28));

            AccrualResult result = accrue(debt, LocalDate.of(2026, 3, 31));

            assertThat(result.interest()).isEqualByComparingTo(MONTHLY);
            assertThat(result.days()).isEqualTo(31);
        }

        @Test
        @DisplayName("a leap February divides by 29, not 28")
        void leapFebruary() {
            CustomerDebt leap = debt(1L, PRINCIPAL, LocalDate.of(2024, 1, 31));
            CustomerDebt common = debt(2L, PRINCIPAL, LocalDate.of(2026, 1, 31));

            // one single day: 0.02 / 29 vs 0.02 / 28
            assertThat(accrue(leap, LocalDate.of(2024, 2, 1)).interest())
                    .isEqualByComparingTo("689.66");
            assertThat(accrue(common, LocalDate.of(2026, 2, 1)).interest())
                    .isEqualByComparingTo("714.29");
            // and a whole leap February is still exactly the monthly rate
            assertThat(accrue(leap, LocalDate.of(2024, 2, 29)).interest())
                    .isEqualByComparingTo(MONTHLY);
        }

        @Test
        @DisplayName("a range crossing a month boundary splits per month and sums")
        void crossesMonthBoundary() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 2, 19));

            AccrualResult result = accrue(debt, LocalDate.of(2026, 3, 10));

            // 9 days of February at 0.02/28 = 6,428.5713
            // 10 days of March    at 0.02/31 = 6,451.6130  -> 12,880.18 after one rounding
            assertThat(result.interest()).isEqualByComparingTo("12880.18");
            assertThat(result.days()).isEqualTo(19);
        }

        @Test
        @DisplayName("12 consecutive months are exactly 12 x the monthly rate, not 12.17 x")
        void twelveMonths() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31));

            AccrualResult result = accrue(debt, LocalDate.of(2027, 1, 31));

            assertThat(result.interest()).isEqualByComparingTo("240000.00");
            assertThat(result.days()).isEqualTo(365);
        }
    }

    @Nested
    @DisplayName("what interest is charged on")
    class Base {

        @Test
        @DisplayName("interest never compounds: the base is principal_remaining only")
        void neverCompounds() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31));

            AccrualResult february = accrue(debt, LocalDate.of(2026, 2, 28));
            debt.accrueInterest(february.interest(), february.upTo());
            AccrualResult march = accrue(debt, LocalDate.of(2026, 3, 31));

            assertThat(february.interest()).isEqualByComparingTo(MONTHLY);
            assertThat(march.interest()).isEqualByComparingTo(MONTHLY);
            assertThat(debt.getInterestRemaining()).isEqualByComparingTo("20000.00");
        }

        @Test
        @DisplayName("a debt with no principal left accrues nothing but keeps its unpaid interest")
        void zeroPrincipalAccruesNothing() {
            CustomerDebt debt = DebtFixtures.debtWithInterest(1L, PRINCIPAL, "45000.00",
                    LocalDate.of(2026, 1, 31));
            debt.reduceForReturn(bd(PRINCIPAL));

            AccrualResult result = accrue(debt, LocalDate.of(2026, 3, 31));

            assertThat(result.interest()).isEqualByComparingTo("0.00");
            assertThat(debt.getInterestRemaining()).isEqualByComparingTo("45000.00");
        }

        @Test
        @DisplayName("a zero rate accrues nothing")
        void zeroRate() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31));

            AccrualResult result = calculator.accrue(debt, bd("0.00"), WaivedDays.none(),
                    LocalDate.of(2026, 3, 31));

            assertThat(result.interest()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("the grace period is never applied twice: only due_date is read (D7)")
        void graceIsNeverAddedTwice() {
            // Same due date, wildly different grace snapshots -> identical interest.
            CustomerDebt noGrace = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31),
                    LocalDate.of(2026, 1, 31), 0);
            CustomerDebt thirtyDays = debt(2L, PRINCIPAL, LocalDate.of(2026, 1, 1),
                    LocalDate.of(2026, 1, 31), 30);

            assertThat(accrue(noGrace, LocalDate.of(2026, 2, 28)).interest())
                    .isEqualByComparingTo(accrue(thirtyDays, LocalDate.of(2026, 2, 28)).interest())
                    .isEqualByComparingTo(MONTHLY);
        }

        @Test
        @DisplayName("the result is rounded once, to scale 2")
        void roundedOnceToScaleTwo() {
            CustomerDebt debt = debt(1L, "333333.33", LocalDate.of(2026, 2, 19));

            AccrualResult result = accrue(debt, LocalDate.of(2026, 3, 10));

            assertThat(result.interest().scale()).isEqualTo(2);
        }
    }

    @Nested
    @DisplayName("waived days are subtracted per segment and unioned by day (D19)")
    class Waivers {

        @Test
        @DisplayName("a fully waived range charges nothing and reports what it skipped")
        void wholeRangeWaived() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31));
            WaivedDays waived = WaivedDays.ofRanges(List.of(
                    new DateRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))));

            AccrualResult result = calculator.accrue(debt, RATE, waived, LocalDate.of(2026, 2, 28));

            assertThat(result.interest()).isEqualByComparingTo("0.00");
            assertThat(result.days()).isZero();
            assertThat(result.waivedAmount()).isEqualByComparingTo(MONTHLY);
            assertThat(result.upTo()).isEqualTo(LocalDate.of(2026, 2, 28));
        }

        @Test
        @DisplayName("only the waived days are skipped inside a partly waived month")
        void partialMonthWaived() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31));
            WaivedDays waived = WaivedDays.ofRanges(List.of(
                    new DateRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 8))));

            AccrualResult result = calculator.accrue(debt, RATE, waived, LocalDate.of(2026, 2, 28));

            assertThat(result.days()).isEqualTo(20);
            assertThat(result.interest()).isEqualByComparingTo("14285.71");
            assertThat(result.waivedAmount()).isEqualByComparingTo("5714.29");
        }

        @Test
        @DisplayName("two overlapping waivers skip a day once, not twice")
        void overlappingWaiversSkipADayOnce() {
            CustomerDebt overlapping = debt(1L, PRINCIPAL, LocalDate.of(2026, 1, 31));
            CustomerDebt single = debt(2L, PRINCIPAL, LocalDate.of(2026, 1, 31));
            WaivedDays twoWaivers = WaivedDays.ofRanges(List.of(
                    new DateRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 6)),
                    new DateRange(LocalDate.of(2026, 2, 4), LocalDate.of(2026, 2, 8))));
            WaivedDays oneWaiver = WaivedDays.ofRanges(List.of(
                    new DateRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 8))));

            AccrualResult union = calculator.accrue(overlapping, RATE, twoWaivers,
                    LocalDate.of(2026, 2, 28));
            AccrualResult plain = calculator.accrue(single, RATE, oneWaiver,
                    LocalDate.of(2026, 2, 28));

            assertThat(union.days()).isEqualTo(20).isEqualTo(plain.days());
            assertThat(union.interest()).isEqualByComparingTo(plain.interest());
            assertThat(union.waivedAmount()).isEqualByComparingTo(plain.waivedAmount());
        }

        @Test
        @DisplayName("a waiver spanning a month boundary is applied in both segments")
        void waiverAcrossMonthBoundary() {
            CustomerDebt debt = debt(1L, PRINCIPAL, LocalDate.of(2026, 2, 19));
            WaivedDays waived = WaivedDays.ofRanges(List.of(
                    new DateRange(LocalDate.of(2026, 2, 25), LocalDate.of(2026, 3, 5))));

            AccrualResult result = calculator.accrue(debt, RATE, waived, LocalDate.of(2026, 3, 10));

            // 19 charged days in total minus 4 waived in February and 5 in March
            assertThat(result.days()).isEqualTo(10);
            assertThat(result.interest()).isEqualByComparingTo("6797.24");
            assertThat(result.waivedAmount()).isEqualByComparingTo("6082.95");
        }
    }
}
