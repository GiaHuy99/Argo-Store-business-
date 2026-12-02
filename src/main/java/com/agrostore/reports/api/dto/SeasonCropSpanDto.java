package com.agrostore.reports.api.dto;

import java.time.LocalDate;

/**
 * One crop row of the customer, with the calendar span the reported year gives it (owner
 * decision 4). {@code customer_crops.planting_month} / {@code expected_harvest_month} are bare
 * months 1–12 with no year, so the year comes from the request and
 * {@code expectedHarvestMonth < plantingMonth} means the season ends in {@code year + 1}.
 */
public record SeasonCropSpanDto(
        String cropType,
        int plantingMonth,
        int expectedHarvestMonth,
        LocalDate from,
        LocalDate to,
        boolean crossesYearBoundary) {
}
