package com.agrostore.expenses.persistence;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

/**
 * FIN-10: {@code java.time.YearMonth} ⟷ {@code CHAR(7)} {@code 'YYYY-MM'}.
 *
 * <p>JPA has no basic type for {@code YearMonth}, and the two alternatives are worse: a
 * {@code DATE} pinned to day 1 invites "is this the month or the 1st?" bugs, and two
 * {@code INT} columns lose the single-column {@code UNIQUE} and the {@code BETWEEN} range
 * scan. {@code 'YYYY-MM'} text sorts and ranges chronologically, so
 * {@code chk_moe_period_month_shape} in {@code V16} and this converter are the same
 * invariant stated twice — once for hand-written SQL, once for the application.
 *
 * <p>Deliberately <b>not</b> {@code autoApply}: it is turned on per attribute with
 * {@code @Convert}, so adding a {@code YearMonth} field elsewhere cannot silently inherit a
 * storage format chosen for this table.
 */
@Converter
public class YearMonthConverter implements AttributeConverter<YearMonth, String> {

    @Override
    public String convertToDatabaseColumn(YearMonth attribute) {
        return attribute == null ? null : attribute.toString(); // ISO 'YYYY-MM'
    }

    @Override
    public YearMonth convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return null;
        }
        try {
            return YearMonth.parse(dbData.trim());
        } catch (DateTimeParseException ex) {
            // Only reachable if a row bypassed chk_moe_period_month_shape; failing loudly
            // beats handing the profit report a null month.
            throw new IllegalStateException("Invalid period_month in database: " + dbData, ex);
        }
    }
}
