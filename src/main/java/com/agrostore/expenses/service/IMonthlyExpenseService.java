package com.agrostore.expenses.service;

import com.agrostore.expenses.api.dto.MonthlyExpenseRequest;
import com.agrostore.expenses.api.dto.MonthlyExpenseResponse;

import java.time.YearMonth;
import java.util.List;

/**
 * FIN-10 write side of the expenses domain, behind {@code /api/v1/expenses/monthly}.
 *
 * <p>Returns DTOs rather than entities: {@code spring.jpa.open-in-view=false}, so a lazy line
 * collection read after the transaction closed would blow up in the serializer rather than in
 * a test.
 */
public interface IMonthlyExpenseService {

    /**
     * Months in the inclusive range that have a record, oldest first. Months with no record are
     * omitted rather than returned as zeros — "nothing entered yet" and "the bill was 0" are
     * different facts, and only the UI can decide how to show the first one.
     *
     * @param from first month, or {@code null} for "11 months before {@code to}"
     * @param to   last month, or {@code null} for the current month
     */
    List<MonthlyExpenseResponse> list(YearMonth from, YearMonth to);

    /** @throws com.agrostore.expenses.exception.ExpensesBusinessException 404 when the month has no record */
    MonthlyExpenseResponse get(YearMonth periodMonth);

    /**
     * Creates the month's record or replaces it wholesale (A1: upsert-only {@code PUT}).
     *
     * <p>Upsert because the month is the identity of the resource and the client always knows
     * it; a create/update pair would race against {@code uk_moe_period_month} for no gain.
     * The line set is replaced, not merged — see
     * {@code MonthlyOperatingExpense#replaceLines}.
     */
    MonthlyExpenseResponse upsert(YearMonth periodMonth, MonthlyExpenseRequest request);

    /** @throws com.agrostore.expenses.exception.ExpensesBusinessException 404 when the month has no record */
    void delete(YearMonth periodMonth);
}
