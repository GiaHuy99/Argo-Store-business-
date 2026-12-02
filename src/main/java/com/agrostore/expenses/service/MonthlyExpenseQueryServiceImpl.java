package com.agrostore.expenses.service;

import com.agrostore.debt.domain.Money;
import com.agrostore.expenses.persistence.MonthlyOperatingExpense;
import com.agrostore.expenses.repository.MonthlyOperatingExpenseRepository;
import com.agrostore.expenses.service.MonthlyExpenseTotals.MonthlyExpenseFigure;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * FIN-10 read-only adapter behind {@link IMonthlyExpenseQueryService}.
 *
 * <p>Separate from {@link MonthlyExpenseServiceImpl} on purpose: {@code reports} gets a bean
 * that physically cannot write, so the profit module keeps its "writes nothing" guarantee
 * even if someone later adds a write method to the CRUD service.
 */
@Service
public class MonthlyExpenseQueryServiceImpl implements IMonthlyExpenseQueryService {

    private final MonthlyOperatingExpenseRepository repository;

    public MonthlyExpenseQueryServiceImpl(MonthlyOperatingExpenseRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public MonthlyExpenseTotals totalsFor(YearMonth firstMonth, YearMonth lastMonth) {
        if (firstMonth == null || lastMonth == null || firstMonth.isAfter(lastMonth)) {
            // A caller asking for an empty or inverted range gets zeros rather than an error:
            // a report period is never a reason to fail a dashboard.
            return new MonthlyExpenseTotals(Money.ZERO, Money.ZERO, 0, List.of());
        }
        List<MonthlyOperatingExpense> records =
                repository.findByPeriodMonthBetweenOrderByPeriodMonthAsc(firstMonth, lastMonth);

        BigDecimal electricity = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;
        List<MonthlyExpenseFigure> months = new ArrayList<>(records.size());
        for (MonthlyOperatingExpense record : records) {
            BigDecimal monthOther = record.otherExpenses();
            electricity = electricity.add(record.getElectricityCost());
            other = other.add(monthOther);
            months.add(new MonthlyExpenseFigure(record.getPeriodMonth(),
                    record.getElectricityCost(), monthOther));
        }
        return new MonthlyExpenseTotals(Money.of(electricity), Money.of(other),
                records.size(), months);
    }
}
