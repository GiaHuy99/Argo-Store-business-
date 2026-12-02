package com.agrostore.reports.domain;

import com.agrostore.reports.exception.InvalidReportRangeException;
import com.agrostore.reports.exception.ReportRangeTooBroadException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * D-F4 without a database — these run on every machine, Docker or not, so the range contract of
 * the brief is covered even when the Testcontainers suite is skipped.
 */
class ReportPeriodTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 27);
    private static final int CAP = 366;

    @Test
    @DisplayName("No parameters ⇒ the current calendar month, taken from the caller's clock date")
    void defaultsToCurrentMonth() {
        ReportPeriod period = ReportPeriod.resolve(null, null, TODAY, CAP);
        assertThat(period.from()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(period.to()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    @DisplayName("Only from ⇒ up to today, so an open-ended request cannot report the future")
    void openEndedRunsToToday() {
        assertThat(ReportPeriod.resolve(LocalDate.of(2026, 11, 10), null, TODAY, CAP).to()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("Only to ⇒ from the first of the current month")
    void onlyToStartsAtMonthStart() {
        assertThat(ReportPeriod.resolve(null, LocalDate.of(2026, 11, 20), TODAY, CAP).from())
                .isEqualTo(LocalDate.of(2026, 11, 1));
    }

    @Test
    @DisplayName("to < from ⇒ INVALID_REPORT_RANGE, not an empty report")
    void rejectsInvertedRange() {
        assertThatThrownBy(() -> ReportPeriod.resolve(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 9), TODAY, CAP))
                .isInstanceOf(InvalidReportRangeException.class)
                .extracting(e -> ((InvalidReportRangeException) e).getCode())
                .isEqualTo("INVALID_REPORT_RANGE");
    }

    @Test
    @DisplayName("The cap counts both ends: 366 days passes, 367 is REPORT_QUERY_TOO_BROAD")
    void capIsInclusiveOfBothEnds() {
        LocalDate from = LocalDate.of(2024, 1, 1);
        assertThat(ReportPeriod.resolve(from, LocalDate.of(2024, 12, 31), TODAY, CAP).days()).isEqualTo(366);

        assertThatThrownBy(() -> ReportPeriod.resolve(from, LocalDate.of(2025, 1, 1), TODAY, CAP))
                .isInstanceOf(ReportRangeTooBroadException.class)
                .extracting(e -> ((ReportRangeTooBroadException) e).getCode())
                .isEqualTo("REPORT_QUERY_TOO_BROAD");
    }

    @Test
    @DisplayName("The SQL window is half-open, so a sale at 23:50 on the last day still counts")
    void windowIsHalfOpen() {
        ReportPeriod period = ReportPeriod.resolve(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), TODAY, CAP);
        assertThat(period.startInclusive()).isEqualTo(LocalDateTime.of(2026, 11, 1, 0, 0));
        assertThat(period.endExclusive()).isEqualTo(LocalDateTime.of(2026, 12, 1, 0, 0));
    }
}
