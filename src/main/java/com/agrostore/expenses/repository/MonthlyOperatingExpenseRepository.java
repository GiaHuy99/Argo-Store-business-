package com.agrostore.expenses.repository;

import com.agrostore.expenses.persistence.MonthlyOperatingExpense;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

public interface MonthlyOperatingExpenseRepository extends JpaRepository<MonthlyOperatingExpense, Long> {

    /**
     * The month is the natural key ({@code uk_moe_period_month}); the lines are fetched with it
     * because every caller sums them immediately.
     */
    @EntityGraph(attributePaths = "lines")
    Optional<MonthlyOperatingExpense> findByPeriodMonth(YearMonth periodMonth);

    /**
     * Inclusive range. {@code period_month} is {@code CHAR(7)} {@code 'YYYY-MM'}, which sorts
     * chronologically as text, so this is an index range scan on the unique key rather than a
     * function over every row. The entity graph keeps the list endpoint and the profit summary
     * at one query instead of one per month (N+1).
     */
    @EntityGraph(attributePaths = "lines")
    List<MonthlyOperatingExpense> findByPeriodMonthBetweenOrderByPeriodMonthAsc(
            YearMonth firstMonth, YearMonth lastMonth);
}
