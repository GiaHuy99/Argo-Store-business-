package com.agrostore.debt.service;

import com.agrostore.debt.domain.DateRange;
import com.agrostore.debt.domain.WaivedDays;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.InterestWaiver;
import com.agrostore.debt.persistence.WaiverScope;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns {@code debt_interest_waivers} rows into the pure {@link WaivedDays} predicate the
 * {@link com.agrostore.debt.domain.InterestCalculator} consumes, and attributes waived days
 * back to the row that caused them (D19).
 *
 * <p>Overlapping waivers are <b>unioned</b>, never summed: a day is skipped once however
 * many rows cover it, and for {@code interest_forgone} it is owned by the lowest-id row
 * covering it, so two overlapping waivers can never both claim the same money.
 */
final class WaiverCoverage {

    private WaiverCoverage() {
    }

    /** The rows that can waive a day of this debt: {@code ALL}, its customer's, or its own. */
    static List<InterestWaiver> applicableTo(List<InterestWaiver> waivers, CustomerDebt debt) {
        List<InterestWaiver> applicable = new ArrayList<>();
        for (InterestWaiver waiver : waivers) {
            if (appliesTo(waiver, debt)) {
                applicable.add(waiver);
            }
        }
        return applicable;
    }

    static boolean appliesTo(InterestWaiver waiver, CustomerDebt debt) {
        return switch (waiver.getScope()) {
            case ALL -> true;
            case CUSTOMER -> waiver.getCustomer() != null
                    && waiver.getCustomer().getId().equals(debt.getCustomer().getId());
            case DEBT -> waiver.getDebt() != null && waiver.getDebt().getId().equals(debt.getId());
        };
    }

    /** The union of the given rows' effective windows — revocation already applied (D19). */
    static WaivedDays waivedDays(List<InterestWaiver> applicable) {
        List<DateRange> ranges = new ArrayList<>();
        for (InterestWaiver waiver : applicable) {
            LocalDate end = waiver.effectiveToDate();
            if (!end.isBefore(waiver.getFromDate())) {
                ranges.add(new DateRange(waiver.getFromDate(), end));
            }
        }
        return WaivedDays.ofRanges(ranges);
    }

    /**
     * How many days of {@code (from, to]} each row owns — the first row (lowest id) covering
     * a day owns it, so the counts sum to the number of distinct waived days and never double
     * count an overlap. Rows that own nothing are left out.
     */
    static Map<InterestWaiver, Long> ownedDays(List<InterestWaiver> applicable,
                                               LocalDate fromExclusive, LocalDate toInclusive) {
        Map<InterestWaiver, Long> owned = new LinkedHashMap<>();
        for (LocalDate day = fromExclusive.plusDays(1); !day.isAfter(toInclusive); day = day.plusDays(1)) {
            for (InterestWaiver waiver : applicable) {
                if (waiver.covers(day)) {
                    owned.merge(waiver, 1L, Long::sum);
                    break;
                }
            }
        }
        return owned;
    }
}
