package com.agrostore.expenses.service;

import com.agrostore.expenses.api.dto.MonthlyExpenseLineRequest;
import com.agrostore.expenses.api.dto.MonthlyExpenseRequest;
import com.agrostore.expenses.api.dto.MonthlyExpenseResponse;
import com.agrostore.expenses.exception.ExpensesBusinessException;
import com.agrostore.expenses.persistence.MonthlyOperatingExpense;
import com.agrostore.expenses.persistence.MonthlyOperatingExpense.LineDraft;
import com.agrostore.expenses.repository.MonthlyOperatingExpenseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FIN-10 write side (contract §C): the upsert, the replace-not-append rule, the two computed
 * totals and the domain errors — all without Spring, so the arithmetic and the error codes are
 * pinned independently of the HTTP layer ({@code MonthlyExpenseApiIT} covers that).
 */
@ExtendWith(MockitoExtension.class)
class MonthlyExpenseServiceImplTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 3);

    /** Fixed, because the list endpoint's default window is relative to "now" (D: last 12 months). */
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-03-15T08:00:00Z"), ZoneId.of("UTC"));

    @Mock private MonthlyOperatingExpenseRepository repository;

    private MonthlyExpenseServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MonthlyExpenseServiceImpl(repository, CLOCK);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static MonthlyExpenseRequest request(String electricity, String... labelAmountPairs) {
        List<MonthlyExpenseLineRequest> lines = new java.util.ArrayList<>();
        for (int i = 0; i < labelAmountPairs.length; i += 2) {
            lines.add(new MonthlyExpenseLineRequest(labelAmountPairs[i], bd(labelAmountPairs[i + 1])));
        }
        return new MonthlyExpenseRequest(bd(electricity), "ghi chú", lines);
    }

    private void repositoryEchoesBackWhatItIsGiven() {
        when(repository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("§C/A1 — upsert creates the month's record when it is absent")
    void upsertCreatesWhenTheMonthIsAbsent() {
        when(repository.findByPeriodMonth(MONTH)).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        repositoryEchoesBackWhatItIsGiven();

        MonthlyExpenseResponse response = service.upsert(MONTH,
                request("380000", "Tiền thuê mặt bằng", "4000000"));

        ArgumentCaptor<MonthlyOperatingExpense> created =
                ArgumentCaptor.forClass(MonthlyOperatingExpense.class);
        verify(repository).save(created.capture());
        assertThat(created.getValue().getPeriodMonth()).isEqualTo(MONTH);

        assertThat(response.periodMonth()).isEqualTo("2026-03");
        assertThat(response.electricityCost()).isEqualByComparingTo("380000.00");
        assertThat(response.lines()).singleElement()
                .satisfies(line -> {
                    assertThat(line.label()).isEqualTo("Tiền thuê mặt bằng");
                    assertThat(line.amount()).isEqualByComparingTo("4000000.00");
                    assertThat(line.sortOrder()).isZero(); // assigned by the server, from the index
                });
    }

    @Test
    @DisplayName("§C/A1 — upsert replaces the existing record instead of inserting a second one")
    void upsertReplacesWhenTheMonthIsPresent() {
        MonthlyOperatingExpense existing = new MonthlyOperatingExpense(MONTH, bd("100000"), "cũ");
        existing.replaceLines(List.of(new LineDraft("Tiền thuê", bd("4000000"))));
        when(repository.findByPeriodMonth(MONTH)).thenReturn(Optional.of(existing));
        repositoryEchoesBackWhatItIsGiven();

        MonthlyExpenseResponse response = service.upsert(MONTH,
                request("900000", "Xăng xe", "150000"));

        verify(repository, never()).save(any()); // no second row for the same month
        assertThat(response.electricityCost()).isEqualByComparingTo("900000.00");
        assertThat(response.note()).isEqualTo("ghi chú");
        assertThat(response.lines()).singleElement()
                .satisfies(line -> assertThat(line.label()).isEqualTo("Xăng xe"));
    }

    @Test
    @DisplayName("§C — the whole line set is replaced, never appended to, and order comes from the request")
    void upsertReplacesTheWholeLineSet() {
        MonthlyOperatingExpense existing = new MonthlyOperatingExpense(MONTH, bd("100000"), null);
        existing.replaceLines(List.of(
                new LineDraft("Tiền thuê", bd("4000000")),
                new LineDraft("Nước", bd("120000")),
                new LineDraft("Internet", bd("250000"))));
        when(repository.findByPeriodMonth(MONTH)).thenReturn(Optional.of(existing));
        repositoryEchoesBackWhatItIsGiven();

        MonthlyExpenseResponse response = service.upsert(MONTH,
                request("100000", "Xăng xe", "150000", "Xăng xe", "90000"));

        // Three old lines gone, two new ones kept — including two rows with the same label,
        // which a label-based merge would have collapsed into one.
        assertThat(response.lines()).hasSize(2);
        assertThat(response.lines()).extracting(line -> line.amount().toPlainString())
                .containsExactly("150000.00", "90000.00");
        assertThat(response.lines()).extracting(line -> line.sortOrder()).containsExactly(0, 1);
    }

    @Test
    @DisplayName("§C — otherExpenses is Σ lines and totalExpenses is electricity + otherExpenses")
    void totalsAreComputedFromTheLines() {
        when(repository.findByPeriodMonth(MONTH)).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        repositoryEchoesBackWhatItIsGiven();

        MonthlyExpenseResponse response = service.upsert(MONTH, request("380000.50",
                "Tiền thuê mặt bằng", "4000000",
                "Nước", "120000.25",
                "Internet", "250000"));

        assertThat(response.otherExpenses()).isEqualByComparingTo("4370000.25");
        assertThat(response.totalExpenses()).isEqualByComparingTo("4750000.75");
        assertThat(response.totalExpenses())
                .isEqualByComparingTo(response.electricityCost().add(response.otherExpenses()));
    }

    @Test
    @DisplayName("§C — a month with electricity only is legitimate: no lines ⇒ otherExpenses 0.00")
    void aMonthWithNoLinesHasZeroOtherExpenses() {
        when(repository.findByPeriodMonth(MONTH)).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        repositoryEchoesBackWhatItIsGiven();

        MonthlyExpenseResponse response = service.upsert(MONTH,
                new MonthlyExpenseRequest(bd("380000"), null, null));

        assertThat(response.lines()).isEmpty();
        assertThat(response.otherExpenses()).isNotNull().isEqualByComparingTo("0.00");
        assertThat(response.totalExpenses()).isEqualByComparingTo("380000.00");
        assertThat(response.note()).isNull();
    }

    @Test
    @DisplayName("§B — GET of a month with no record is MONTHLY_EXPENSE_NOT_FOUND / 404")
    void getOfAMissingMonthIsNotFound() {
        when(repository.findByPeriodMonth(MONTH)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(MONTH))
                .isInstanceOf(ExpensesBusinessException.class)
                .satisfies(thrown -> {
                    ExpensesBusinessException ex = (ExpensesBusinessException) thrown;
                    assertThat(ex.getCode()).isEqualTo(ExpensesBusinessException.MONTHLY_EXPENSE_NOT_FOUND);
                    assertThat(ex.getStatus()).isEqualTo(404);
                    assertThat(ex.getDetail()).isEqualTo("2026-03");
                });
    }

    @Test
    @DisplayName("§B — DELETE of a month with no record is MONTHLY_EXPENSE_NOT_FOUND, and deletes nothing")
    void deleteOfAMissingMonthIsNotFound() {
        when(repository.findByPeriodMonth(MONTH)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(MONTH))
                .isInstanceOf(ExpensesBusinessException.class)
                .extracting(thrown -> ((ExpensesBusinessException) thrown).getCode())
                .isEqualTo(ExpensesBusinessException.MONTHLY_EXPENSE_NOT_FOUND);
        verify(repository, never()).delete(any());
    }

    @Test
    @DisplayName("§B — an inverted month range is INVALID_EXPENSE_MONTH / 400, not an empty list")
    void invertedRangeIsAnInvalidMonth() {
        assertThatThrownBy(() -> service.list(YearMonth.of(2026, 5), YearMonth.of(2026, 3)))
                .isInstanceOf(ExpensesBusinessException.class)
                .satisfies(thrown -> {
                    ExpensesBusinessException ex = (ExpensesBusinessException) thrown;
                    assertThat(ex.getCode()).isEqualTo(ExpensesBusinessException.INVALID_EXPENSE_MONTH);
                    assertThat(ex.getStatus()).isEqualTo(400);
                });
        verify(repository, never()).findByPeriodMonthBetweenOrderByPeriodMonthAsc(any(), any());
    }

    @Test
    @DisplayName("§B — a month that is not a month is INVALID_EXPENSE_MONTH / 400")
    void malformedMonthIsAnInvalidMonth() {
        ExpensesBusinessException ex = ExpensesBusinessException.invalidMonth("2026-13");

        assertThat(ex.getCode()).isEqualTo(ExpensesBusinessException.INVALID_EXPENSE_MONTH);
        assertThat(ex.getStatus()).isEqualTo(400);
        assertThat(ex.getDetail()).isEqualTo("2026-13");
    }

    @Test
    @DisplayName("§B — more than 36 months in one list is EXPENSE_RANGE_TOO_BROAD / 400")
    void tooBroadARangeIsRefused() {
        assertThatThrownBy(() -> service.list(YearMonth.of(2020, 1), YearMonth.of(2026, 1)))
                .isInstanceOf(ExpensesBusinessException.class)
                .extracting(thrown -> ((ExpensesBusinessException) thrown).getCode())
                .isEqualTo(ExpensesBusinessException.EXPENSE_RANGE_TOO_BROAD);
    }

    @Test
    @DisplayName("Defence in depth — negative money is refused with INVALID_EXPENSE_AMOUNT before any write")
    void negativeMoneyIsRefusedByTheService() {
        assertThatThrownBy(() -> service.upsert(MONTH,
                new MonthlyExpenseRequest(bd("-1"), null, List.of())))
                .isInstanceOf(ExpensesBusinessException.class)
                .extracting(thrown -> ((ExpensesBusinessException) thrown).getCode())
                .isEqualTo(ExpensesBusinessException.INVALID_EXPENSE_AMOUNT);

        assertThatThrownBy(() -> service.upsert(MONTH, new MonthlyExpenseRequest(bd("100000"), null,
                List.of(new MonthlyExpenseLineRequest("Xăng xe", bd("-5"))))))
                .isInstanceOf(ExpensesBusinessException.class)
                .extracting(thrown -> ((ExpensesBusinessException) thrown).getCode())
                .isEqualTo(ExpensesBusinessException.INVALID_EXPENSE_AMOUNT);

        verify(repository, never()).save(any());
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("§C — the default list window is the current month and the eleven before it")
    void defaultListWindowIsTwelveMonthsEndingNow() {
        when(repository.findByPeriodMonthBetweenOrderByPeriodMonthAsc(any(), any()))
                .thenReturn(List.of());

        assertThat(service.list(null, null)).isEmpty();

        verify(repository).findByPeriodMonthBetweenOrderByPeriodMonthAsc(
                YearMonth.of(2025, 4), YearMonth.of(2026, 3));
    }
}
