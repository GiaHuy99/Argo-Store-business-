package com.agrostore.expenses.api;

import com.agrostore.expenses.api.dto.MonthlyExpenseRequest;
import com.agrostore.expenses.api.dto.MonthlyExpenseResponse;
import com.agrostore.expenses.exception.ExpensesBusinessException;
import com.agrostore.expenses.service.IMonthlyExpenseService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * FIN-10: the shop's monthly operating expenses — the numbers the profit dashboard subtracts.
 *
 * <p>Gated exactly like {@code ProfitReportController}: who pays the electricity bill is the
 * owner's business, not a clerk's, so the whole class is {@code ADMIN}/{@code MANAGER}
 * (D-X2). The month is always a path variable or query parameter in {@code YYYY-MM} form, so
 * the URL and the body can never disagree about which month is being edited.
 */
@RestController
@RequestMapping("/api/v1/expenses/monthly")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class MonthlyExpenseController {

    private final IMonthlyExpenseService service;

    public MonthlyExpenseController(IMonthlyExpenseService service) {
        this.service = service;
    }

    /**
     * Months in the range that have a record, oldest first.
     *
     * <p>Both parameters are optional; omitting them lists the last 12 months ending this one.
     * Months with nothing entered are omitted rather than returned as zeros.
     *
     * @param from inclusive first month, {@code YYYY-MM}
     * @param to   inclusive last month, {@code YYYY-MM}
     */
    @GetMapping
    public List<MonthlyExpenseResponse> list(@RequestParam(required = false) String from,
                                             @RequestParam(required = false) String to) {
        return service.list(parseOptional(from), parseOptional(to));
    }

    @GetMapping("/{periodMonth}")
    public MonthlyExpenseResponse get(@PathVariable String periodMonth) {
        return service.get(parseRequired(periodMonth));
    }

    /**
     * Upsert (contract A1): creates the month's record when absent, replaces it when present,
     * and returns {@code 200} with the stored resource either way. Not {@code 201} — the
     * client cannot tell the two apart and has no use for the difference.
     */
    @PutMapping("/{periodMonth}")
    public MonthlyExpenseResponse upsert(@PathVariable String periodMonth,
                                         @Valid @RequestBody MonthlyExpenseRequest request) {
        return service.upsert(parseRequired(periodMonth), request);
    }

    @DeleteMapping("/{periodMonth}")
    public ResponseEntity<Void> delete(@PathVariable String periodMonth) {
        service.delete(parseRequired(periodMonth));
        return ResponseEntity.noContent().build();
    }

    /**
     * Parsed here rather than through {@code @DateTimeFormat} so a malformed month is a
     * 400 carrying {@code INVALID_EXPENSE_MONTH}, not the message-less 400 Spring produces
     * for a type-conversion failure — the screen needs the code to show the right hint.
     */
    private static YearMonth parseRequired(String raw) {
        try {
            return YearMonth.parse(raw.trim());
        } catch (DateTimeParseException | NullPointerException ex) {
            throw ExpensesBusinessException.invalidMonth(raw);
        }
    }

    private static YearMonth parseOptional(String raw) {
        return raw == null || raw.isBlank() ? null : parseRequired(raw);
    }
}
