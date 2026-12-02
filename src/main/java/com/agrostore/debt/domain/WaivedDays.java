package com.agrostore.debt.domain;

import java.time.LocalDate;
import java.util.List;

/**
 * The union of every waiver covering one debt (DEBT-13, D19). Because it is a predicate
 * over days, overlapping waivers are unioned rather than summed: a day is skipped once
 * however many waivers cover it.
 *
 * <p>Built once per customer per run by the accrual service, so the calculator stays pure
 * and does no queries.
 */
public interface WaivedDays {

    boolean isWaived(LocalDate day);

    /** How many days in the inclusive range {@code [from, to]} are waived. */
    default long countIn(LocalDate from, LocalDate to) {
        long waived = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (isWaived(d)) {
                waived++;
            }
        }
        return waived;
    }

    static WaivedDays none() {
        return day -> false;
    }

    /** Ranges may overlap freely; the result is their union by day. */
    static WaivedDays ofRanges(List<DateRange> ranges) {
        if (ranges == null || ranges.isEmpty()) {
            return none();
        }
        List<DateRange> snapshot = List.copyOf(ranges);
        return day -> snapshot.stream().anyMatch(r -> r.contains(day));
    }
}
