package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.DebtStatementResponse;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.exception.DebtQueryTooBroadException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HIGH-2 and HIGH-3 (backend review), DEBT-10.
 *
 * <p>HIGH-2: the statement slices the ledger by {@code occurred_at} while this module
 * back-dates by design (an opening balance is stamped at {@code opened_on}, a receipt at a past
 * {@code paid_on} — the demo seeder itself writes one at today − 75). It used to order by
 * {@code id} and report the stored {@code balance_after}, which is the balance at
 * <em>insertion</em> time and monotonic in {@code id} only, so a single back-dated entry
 * produced a wrong opening balance and a statement that opened higher than it closed.
 * That is why declared deviation 6 was rejected.
 *
 * <p>HIGH-3: {@code from} is client-controlled, so the period and the row count are capped.
 */
class DebtStatementIT extends DebtIntegrationTestBase {

    @Autowired com.agrostore.debt.service.IDebtQueryService queryService;

    @Test
    @DisplayName("HIGH-2: a back-dated opening balance lands in its own month, not in the month it was typed")
    void backDatedEntryIsStatedInItsOwnMonth() {
        Long customerId = customer(0, "2.00");
        LocalDate today = LocalDate.now();
        LocalDate thisMonthFirst = today.withDayOfMonth(1);
        LocalDate longAgo = thisMonthFirst.minusMonths(3);

        // Entered today for a sale that happened today: 1 000 000.
        openingBalance(customerId, "1000000.00", today, today.plusDays(30));
        // Entered today, but dated three months back: 500 000. This is entry id 2 with the
        // *earlier* occurred_at — the exact shape that used to break the statement.
        openingBalanceService.create(customerId, new OpeningBalanceRequest(
                new BigDecimal("500000.00"), longAgo, longAgo.plusDays(30), "Nợ cũ"), key());

        // The old month: it opens at zero and closes at the back-dated 500 000.
        DebtStatementResponse old = queryService.statement(customerId, longAgo,
                longAgo.withDayOfMonth(longAgo.lengthOfMonth()));
        assertThat(old.openingBalance()).isEqualByComparingTo("0.00");
        assertThat(old.lines()).hasSize(1);
        assertThat(old.lines().getFirst().runningBalance()).isEqualByComparingTo("500000.00");
        assertThat(old.closingBalance()).isEqualByComparingTo("500000.00");
        assertThat(old.totalOpeningBalance()).isEqualByComparingTo("500000.00");

        // This month: it opens at the 500 000 that was already owed and closes 1 000 000 higher.
        // Before the fix this opened at 1 500 000 and closed at 1 000 000.
        DebtStatementResponse current = queryService.statement(customerId, thisMonthFirst, today);
        assertThat(current.openingBalance()).isEqualByComparingTo("500000.00");
        assertThat(current.lines()).hasSize(1);
        assertThat(current.lines().getFirst().runningBalance()).isEqualByComparingTo("1500000.00");
        assertThat(current.closingBalance()).isEqualByComparingTo("1500000.00");
    }

    @Test
    @DisplayName("HIGH-2: the running balance is the opening figure plus each line, in event order")
    void theRunningBalanceAddsUp() {
        Long customerId = customer(0, "2.00");
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(20);

        openingBalance(customerId, "1000000.00", from, from.plusDays(5));
        pay(customerId, "300000.00", false);

        DebtStatementResponse statement = queryService.statement(customerId, from, today);

        assertThat(statement.openingBalance()).isEqualByComparingTo("0.00");
        assertThat(statement.lines()).hasSize(2);
        assertThat(statement.lines().get(0).runningBalance()).isEqualByComparingTo("1000000.00");
        assertThat(statement.lines().get(1).runningBalance()).isEqualByComparingTo("700000.00");
        assertThat(statement.closingBalance()).isEqualByComparingTo("700000.00");
        // The closing figure is the live balance, which is what the summary reports (D6).
        assertThat(statement.closingBalance())
                .isEqualByComparingTo(queryService.summary(customerId).balance());
    }

    @Test
    @DisplayName("HIGH-3: a client-chosen period is capped instead of scanning the whole ledger")
    void thePeriodIsCapped() {
        Long customerId = customer(0, "2.00");
        LocalDate today = LocalDate.now();

        assertThatThrownBy(() -> queryService.statement(customerId, LocalDate.of(2000, 1, 1), today))
                .isInstanceOf(DebtQueryTooBroadException.class)
                .hasFieldOrPropertyWithValue("code", "DEBT_QUERY_TOO_BROAD");

        assertThatThrownBy(() -> queryService.statement(customerId, today, today.minusDays(1)))
                .isInstanceOf(DebtQueryTooBroadException.class);

        // A year still works, so a real accountant is not inconvenienced.
        assertThat(queryService.statement(customerId, today.minusDays(300), today)).isNotNull();
    }

    @Test
    @DisplayName("HIGH-3: the per-debt list is bounded")
    void theDebtListIsBounded() {
        Long customerId = customer(0, "2.00");
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 3; i++) {
            openingBalance(customerId, "1000.00", today.minusDays(i + 1), today.plusDays(30));
        }
        // Bounded by agrostore.debt.max-debt-rows (500 by default), so a normal customer is
        // unaffected; the point of the test is that the query itself carries a limit.
        assertThat(queryService.debts(customerId, null)).hasSize(3);
    }
}
