package com.agrostore.reports.domain;

import com.agrostore.reports.exception.InvalidReportRangeException;
import com.agrostore.reports.exception.ReportRangeTooBroadException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * The reporting period of every FIN-01…09 figure: two inclusive local calendar dates (D-F4).
 *
 * <p>Pure Java — {@code today} is passed in by the service, which takes it from the injected
 * {@code Clock}, so no report ever asks the database for a {@code CURDATE()} (TRD §6.1 item 6:
 * the MySQL container runs in UTC while the shop runs in {@code Asia/Ho_Chi_Minh}).
 *
 * <p>{@link #startInclusive()} / {@link #endExclusive()} exist because the documents this module
 * reads are {@code TIMESTAMP}s: a sale at 23:50 must land on its own day, which
 * {@code BETWEEN from AND to} on a bare date silently loses.
 */
public record ReportPeriod(LocalDate from, LocalDate to) {

    public ReportPeriod {
        if (from == null || to == null) {
            throw new InvalidReportRangeException("Kỳ báo cáo cần cả ngày bắt đầu và ngày kết thúc");
        }
        if (to.isBefore(from)) {
            throw new InvalidReportRangeException(
                    "Ngày kết thúc phải sau hoặc bằng ngày bắt đầu: " + from + ".." + to);
        }
    }

    /**
     * The factory of D-F4. Both ends absent ⇒ the current calendar month; one end absent ⇒ the
     * first of the current month / today respectively, like {@code GET /debt/statement}.
     *
     * @throws InvalidReportRangeException  {@code to} is before {@code from}
     * @throws ReportRangeTooBroadException the span exceeds {@code maxRangeDays}
     */
    public static ReportPeriod resolve(LocalDate from, LocalDate to, LocalDate today,
                                       int maxRangeDays) {
        LocalDate firstOfMonth = today.withDayOfMonth(1);
        LocalDate periodFrom = from != null ? from : firstOfMonth;
        LocalDate periodTo;
        if (to != null) {
            periodTo = to;
        } else if (from == null) {
            periodTo = firstOfMonth.plusMonths(1).minusDays(1);
        } else {
            periodTo = today;
        }
        ReportPeriod period = new ReportPeriod(periodFrom, periodTo);
        if (period.days() > maxRangeDays) {
            throw new ReportRangeTooBroadException("Kỳ báo cáo tối đa " + maxRangeDays
                    + " ngày, hãy thu hẹp khoảng thời gian");
        }
        return period;
    }

    /** Both ends inclusive, so a single day is 1. */
    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    /** Lower bound for a {@code TIMESTAMP} comparison, inclusive. */
    public LocalDateTime startInclusive() {
        return from.atStartOfDay();
    }

    /** Upper bound for a {@code TIMESTAMP} comparison, <em>exclusive</em> — never {@code BETWEEN}. */
    public LocalDateTime endExclusive() {
        return to.plusDays(1).atStartOfDay();
    }
}
