package com.agrostore.debt.it;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contracts §H "Lookup speed": 500 customers × 20 debts seeded, then
 * {@code GET /api/v1/debt/lookup} and {@code GET /api/v1/customers/{id}/debt} must answer in
 * under a second each.
 *
 * <p>The book is seeded with plain SQL on purpose: going through the real write path would
 * mean 10 000 ledger appends and would measure the seeding, not the lookup. The rows are
 * consistent with the caches they imply, so {@code /debt/reconcile} stays clean.
 *
 * <p>Due dates are in the future, except for the one customer the overdue-aggregate path is
 * measured on, so that this fixture does not flood the DEBT-11 list of the other tests.
 *
 * <p>Every date is computed in Java from the application's {@link java.time.Clock} and bound as
 * a parameter. It used to be {@code DATE_ADD(CURDATE(), INTERVAL ? DAY)}, which is the database
 * container's today (UTC) rather than the application's today: in {@code Asia/Ho_Chi_Minh}
 * (UTC+7) the two are a day apart between 00:00 and 07:00 local, so {@code daysOverdue} came
 * out as 21 instead of 20 for anyone running the suite in the morning — and never on GitHub's
 * UTC runners.
 */
@AutoConfigureMockMvc
@WithMockUser
@TestInstance(TestInstance.Lifecycle.PER_CLASS) // seed the 10 000-row book once, not per test
class DebtLookupIT extends DebtIntegrationTestBase {

    private static final int CUSTOMERS = 500;
    private static final int DEBTS_PER_CUSTOMER = 20;
    private static final long BUDGET_MILLIS = 1_000L;
    private static final String MARKER = "0777";

    @Autowired MockMvc mvc;

    private List<Long> seeded;
    private Long overdueCustomerId;

    @BeforeEach
    void seedBook() {
        if (seeded != null) {
            return;
        }
        seeded = new ArrayList<>(CUSTOMERS);
        LocalDate today = today();
        Timestamp createdAt = Timestamp.valueOf(nowFromClock());
        // 500 customers, each with a phone that shares a searchable prefix
        List<Object[]> customerRows = new ArrayList<>(CUSTOMERS);
        for (int i = 0; i < CUSTOMERS; i++) {
            // the caches match the 20 debts seeded below: 20 × 100 000 principal, 20 × 1 000 interest
            customerRows.add(new Object[]{"Perf " + i, MARKER + String.format("%06d", i),
                    createdAt, "2000000.00", "20000.00"});
        }
        jdbc.batchUpdate("""
                INSERT INTO customers (full_name, phone, credit_limit, debt_interest_rate,
                                        debt_interest_grace_days, created_at, is_active,
                                        debt_principal, debt_interest, debt_prepaid)
                VALUES (?, ?, 50000000.00, 2.00, 0, ?, TRUE, ?, ?, 0)
                """, customerRows);

        seeded.addAll(jdbc.queryForList(
                "SELECT id FROM customers WHERE phone LIKE ? ORDER BY id", Long.class,
                MARKER + "%"));
        overdueCustomerId = seeded.get(0);

        List<Object[]> debtRows = new ArrayList<>(CUSTOMERS * DEBTS_PER_CUSTOMER);
        for (Long customerId : seeded) {
            boolean overdue = customerId.equals(overdueCustomerId);
            for (int d = 1; d <= DEBTS_PER_CUSTOMER; d++) {
                // The overdue customer's oldest debt is exactly DEBTS_PER_CUSTOMER days past
                // due; everyone else's dates are in the future.
                LocalDate openedOn = today.plusDays(overdue ? -d - 30 : d);
                LocalDate dueDate = today.plusDays(overdue ? -d : d + 30);
                debtRows.add(new Object[]{customerId, "100000.00", "100000.00", "1000.00",
                        "1000.00", Date.valueOf(openedOn), Date.valueOf(dueDate), createdAt});
            }
        }
        jdbc.batchUpdate("""
                INSERT INTO customer_debts (customer_id, origin_type, principal_amount,
                        principal_remaining, interest_accrued, interest_remaining, opened_on,
                        due_date, grace_days_granted, status, created_at)
                VALUES (?, 'OPENING_BALANCE', ?, ?, ?, ?, ?, ?, 0, 'OPEN', ?)
                """, debtRows);
    }

    @Test
    @DisplayName("§H: lookup over 500 customers × 20 debts answers in under 1s")
    void lookupIsFast() throws Exception {
        assertThat(count("customer_debts")).isGreaterThanOrEqualTo(
                (long) CUSTOMERS * DEBTS_PER_CUSTOMER);

        // warm the context and the statement caches, then measure
        mvc.perform(get("/api/v1/debt/lookup").param("q", MARKER)).andExpect(status().isOk());

        long start = System.nanoTime();
        mvc.perform(get("/api/v1/debt/lookup").param("q", MARKER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(10))
                .andExpect(jsonPath("$[0].balance").value(2020000.00));
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;
        assertThat(elapsedMillis).isLessThan(BUDGET_MILLIS);
    }

    @Test
    @DisplayName("§H: the debt summary of a customer with 20 debts answers in under 1s")
    void summaryIsFast() throws Exception {
        Long customerId = seeded.get(CUSTOMERS / 2);
        mvc.perform(get("/api/v1/customers/{id}/debt", customerId)).andExpect(status().isOk());

        long start = System.nanoTime();
        mvc.perform(get("/api/v1/customers/{id}/debt", customerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value(2000000.00))
                .andExpect(jsonPath("$.interest").value(20000.00))
                .andExpect(jsonPath("$.balance").value(2020000.00))
                .andExpect(jsonPath("$.openDebtCount").value(DEBTS_PER_CUSTOMER))
                .andExpect(jsonPath("$.overdueAmount").value(0));
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;
        assertThat(elapsedMillis).isLessThan(BUDGET_MILLIS);
    }

    @Test
    @DisplayName("the seeded dates come from the application clock, not the database's CURDATE()")
    void seedingUsesTheApplicationClock() {
        Date oldest = jdbc.queryForObject(
                "SELECT MIN(due_date) FROM customer_debts WHERE customer_id = ?",
                Date.class, overdueCustomerId);
        LocalDate oldestDueDate = oldest.toLocalDate();

        // The pin that catches the timezone split: with DATE_ADD(CURDATE(), ...) this was
        // today() − 21 whenever the container's UTC day was behind the machine's local day.
        assertThat(oldestDueDate).isEqualTo(today().minusDays(DEBTS_PER_CUSTOMER));
    }

    @Test
    @DisplayName("The overdue aggregate is reported per hit, not recomputed per debt")
    void lookupReportsOverdue() throws Exception {
        mvc.perform(get("/api/v1/debt/lookup")
                        .param("q", MARKER + String.format("%06d", 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].customerId").value(overdueCustomerId))
                .andExpect(jsonPath("$[0].overdueAmount").value(2020000.00))
                .andExpect(jsonPath("$[0].daysOverdue").value(20));
    }

    @Test
    @DisplayName("The seeded book is consistent: /debt/reconcile reports none of these customers")
    void seededBookReconciles() {
        List<Long> diverged = allDivergences().stream()
                .map(comparison -> comparison.customerId())
                .filter(seeded::contains)
                .toList();
        assertThat(diverged).isEmpty();
    }
}
