package com.agrostore.debt.domain;

import java.time.LocalDate;

/** An inclusive day range. Used to feed {@link WaivedDays} without dragging JPA into the domain. */
public record DateRange(LocalDate from, LocalDate to) {

    public DateRange {
        if (from == null || to == null) {
            throw new IllegalArgumentException("A date range needs both ends");
        }
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("Range ends before it starts: " + from + ".." + to);
        }
    }

    public boolean contains(LocalDate day) {
        return !day.isBefore(from) && !day.isAfter(to);
    }
}
