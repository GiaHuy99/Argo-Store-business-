package com.agrostore.reports.domain;

import com.agrostore.reports.exception.InvalidReportRangeException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;

/**
 * The calendar span a crop row covers in a given year (owner decision 4, FIN-07).
 *
 * <p>{@code customer_crops.planting_month} and {@code expected_harvest_month} are bare months
 * 1–12 with no year (Feature_map §7.1), so a season cannot be dated without being told which
 * year to read them in. The {@code year} request parameter supplies it, defaulting to the current
 * year from the injected {@code Clock}. A harvest month <em>before</em> the planting month is a
 * season that crosses midnight of 31 December: it ends in {@code year + 1}.
 *
 * <p>Pure Java, no Spring (D-F1).
 *
 * @param from inclusive, the first day of the planting month
 * @param to   inclusive, the last day of the harvest month
 */
public record CropSeasonSpan(int plantingMonth, int expectedHarvestMonth,
                             LocalDate from, LocalDate to, boolean crossesYearBoundary) {

    public static CropSeasonSpan of(int year, int plantingMonth, int expectedHarvestMonth) {
        if (plantingMonth < 1 || plantingMonth > 12
                || expectedHarvestMonth < 1 || expectedHarvestMonth > 12) {
            throw new InvalidReportRangeException("Tháng trồng / tháng thu hoạch phải trong 1–12, nhận được "
                    + plantingMonth + " → " + expectedHarvestMonth);
        }
        boolean wraps = expectedHarvestMonth < plantingMonth;
        LocalDate from = YearMonth.of(year, plantingMonth).atDay(1);
        LocalDate to = YearMonth.of(wraps ? year + 1 : year, expectedHarvestMonth).atEndOfMonth();
        return new CropSeasonSpan(plantingMonth, expectedHarvestMonth, from, to, wraps);
    }

    /**
     * The widest span across every crop row of one customer: earliest start, latest end. A
     * customer with coffee (planting 4) and pepper (planting 11 → harvest 2) is reported over
     * one period covering both, and the response says so — picking one crop silently would
     * under-report, and reporting several periods is not what the owner asked for.
     */
    public static CropSeasonSpan widest(Collection<CropSeasonSpan> spans) {
        if (spans == null || spans.isEmpty()) {
            throw new InvalidReportRangeException(
                    "Khách hàng chưa có hồ sơ cây trồng nên không suy ra được kỳ mùa vụ");
        }
        CropSeasonSpan earliest = spans.stream().min((a, b) -> a.from.compareTo(b.from)).orElseThrow();
        CropSeasonSpan latest = spans.stream().max((a, b) -> a.to.compareTo(b.to)).orElseThrow();
        return new CropSeasonSpan(earliest.plantingMonth, latest.expectedHarvestMonth,
                earliest.from, latest.to, latest.to.getYear() > earliest.from.getYear());
    }
}
