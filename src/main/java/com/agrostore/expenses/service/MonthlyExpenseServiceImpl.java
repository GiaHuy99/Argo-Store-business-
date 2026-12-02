package com.agrostore.expenses.service;

import com.agrostore.expenses.api.dto.MonthlyExpenseLineRequest;
import com.agrostore.expenses.api.dto.MonthlyExpenseRequest;
import com.agrostore.expenses.api.dto.MonthlyExpenseResponse;
import com.agrostore.expenses.exception.ExpensesBusinessException;
import com.agrostore.expenses.persistence.MonthlyOperatingExpense;
import com.agrostore.expenses.persistence.MonthlyOperatingExpense.LineDraft;
import com.agrostore.expenses.repository.MonthlyOperatingExpenseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** CRUD behind {@code /api/v1/expenses/monthly} (FIN-10). */
@Service
public class MonthlyExpenseServiceImpl implements IMonthlyExpenseService {

    /** Default window of the list endpoint: this month and the eleven before it. */
    static final int DEFAULT_MONTHS = 12;

    /**
     * Cap on one list request. Three years is more history than the screen can use, and it
     * keeps a hand-typed {@code from=1900-01} from scanning the whole table.
     */
    static final int MAX_MONTHS = 36;

    private static final Logger log = LoggerFactory.getLogger(MonthlyExpenseServiceImpl.class);

    private final MonthlyOperatingExpenseRepository repository;
    private final Clock clock;

    public MonthlyExpenseServiceImpl(MonthlyOperatingExpenseRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MonthlyExpenseResponse> list(YearMonth from, YearMonth to) {
        YearMonth last = to == null ? YearMonth.now(clock) : to;
        YearMonth first = from == null ? last.minusMonths(DEFAULT_MONTHS - 1L) : from;
        if (first.isAfter(last)) {
            throw ExpensesBusinessException.invalidRange(first, last);
        }
        long months = first.until(last, ChronoUnit.MONTHS) + 1;
        if (months > MAX_MONTHS) {
            throw ExpensesBusinessException.rangeTooBroad((int) Math.min(months, Integer.MAX_VALUE), MAX_MONTHS);
        }
        return repository.findByPeriodMonthBetweenOrderByPeriodMonthAsc(first, last).stream()
                .map(MonthlyExpenseResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public MonthlyExpenseResponse get(YearMonth periodMonth) {
        return MonthlyExpenseResponse.from(require(periodMonth));
    }

    @Override
    @Transactional
    public MonthlyExpenseResponse upsert(YearMonth periodMonth, MonthlyExpenseRequest request) {
        requireNonNegative(request);
        MonthlyOperatingExpense expense = repository.findByPeriodMonth(periodMonth)
                .orElseGet(() -> repository.save(new MonthlyOperatingExpense(periodMonth,
                        request.electricityCost(), request.note())));
        expense.changeElectricityCost(request.electricityCost());
        expense.changeNote(request.note());
        expense.replaceLines(request.linesOrEmpty().stream()
                .map(line -> new LineDraft(line.label(), line.amount()))
                .toList());
        // Flush now so a concurrent upsert of the same month fails here, inside the
        // transaction, rather than while the response is being serialized.
        MonthlyOperatingExpense saved;
        try {
            saved = repository.saveAndFlush(expense);
        } catch (DataIntegrityViolationException ex) {
            // uk_moe_period_month: another session inserted this same new month between our
            // findByPeriodMonth and this flush. Surface a coded 409 the UI can explain, not the
            // bare 500 a leaked DataIntegrityViolationException would produce.
            log.warn("monthly_expense_upsert_conflict month={}", periodMonth);
            throw ExpensesBusinessException.concurrentWrite(periodMonth);
        }
        log.info("monthly_expense_upserted month={} electricity={} lines={}",
                periodMonth, saved.getElectricityCost(), saved.getLines().size());
        return MonthlyExpenseResponse.from(saved);
    }

    @Override
    @Transactional
    public void delete(YearMonth periodMonth) {
        repository.delete(require(periodMonth)); // monthly_expense_lines cascades
        log.info("monthly_expense_deleted month={}", periodMonth);
    }

    private MonthlyOperatingExpense require(YearMonth periodMonth) {
        return repository.findByPeriodMonth(periodMonth)
                .orElseThrow(() -> ExpensesBusinessException.monthNotFound(periodMonth));
    }

    /**
     * Defence in depth behind {@code @DecimalMin("0")}: the CHECK constraints would reject a
     * negative amount at flush with a 500, and this domain is money, so the service states the
     * invariant itself instead of trusting one annotation.
     */
    private void requireNonNegative(MonthlyExpenseRequest request) {
        if (isNegative(request.electricityCost())) {
            throw ExpensesBusinessException.negativeAmount("electricityCost");
        }
        for (MonthlyExpenseLineRequest line : request.linesOrEmpty()) {
            if (isNegative(line.amount())) {
                throw ExpensesBusinessException.negativeAmount("lines[].amount");
            }
        }
    }

    private static boolean isNegative(BigDecimal value) {
        return value != null && value.signum() < 0;
    }
}
