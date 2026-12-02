package com.agrostore.reports.api.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * {@code GET /by-season?customerId&year} (TRD §6.3, FIN-07, owner decision 4).
 *
 * <p>The period is <b>derived</b>, not given: {@code from}/{@code to} are the widest span across
 * the customer's crop rows for {@code year}, and {@code spansMultipleCrops} says so explicitly so
 * the screen can never present a multi-crop span as if it were one season.
 *
 * @param figures the customer's accrued goods margin plus the interest they paid over that span —
 *                the same shape as a {@code by-customer} row, so one component renders both
 */
public record SeasonProfitResponse(
        Long customerId,
        String fullName,
        int year,
        LocalDate from,
        LocalDate to,
        boolean crossesYearBoundary,
        int cropCount,
        boolean spansMultipleCrops,
        List<SeasonCropSpanDto> crops,
        CustomerProfitRow figures) {
}
