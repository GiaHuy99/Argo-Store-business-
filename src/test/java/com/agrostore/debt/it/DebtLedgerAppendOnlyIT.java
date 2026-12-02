package com.agrostore.debt.it;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison;
import com.agrostore.debt.exception.DebtLedgerInvariantException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.repository.DebtLedgerRepository;
import com.agrostore.debt.service.LedgerEntryCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Step 3 guard rails: the ledger is append-only (D4), a broken invariant rolls the whole
 * transaction back, and the reconcile service reports divergence without repairing it (D5).
 */
class DebtLedgerAppendOnlyIT extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    @Test
    @DisplayName("a delta that does not match customer_debts raises DEBT_LEDGER_INVARIANT")
    void mismatchedDeltaIsRejected() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        long entriesBefore = ledgerRepository.countByCustomerId(customerId);

        // The caller claims another 500,000 of principal without touching any debt row.
        DebtLedgerInvariantException thrown = catchThrowableOfType(
                DebtLedgerInvariantException.class,
                () -> transactions.execute(status -> {
                    Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
                    return ledgerService.append(LedgerEntryCommand.saleDebt(locked, null,
                            bd("500000.00"), null, DUE.atStartOfDay(), "phantom debt"));
                }));

        assertThat(thrown).isNotNull();
        assertThat(thrown.getCode()).isEqualTo("DEBT_LEDGER_INVARIANT");
        assertThat(thrown.getStatus()).isEqualTo(500);
        assertThat(thrown.getMessage()).contains("debt_principal");
        // rolled back: neither the entry nor the cache moved
        assertThat(ledgerRepository.countByCustomerId(customerId)).isEqualTo(entriesBefore);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
    }

    @Test
    @DisplayName("a cache that would go negative raises DEBT_LEDGER_INVARIANT and rolls back")
    void negativeCacheIsRejected() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "100000.00", OPENED, DUE);

        DebtLedgerInvariantException thrown = catchThrowableOfType(
                DebtLedgerInvariantException.class,
                () -> transactions.execute(status -> {
                    Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
                    return ledgerService.append(LedgerEntryCommand.payment(locked, bd("250000.00"),
                            bd("0.00"), bd("0.00"), null, DUE.atStartOfDay(), "over-applied"));
                }));

        assertThat(thrown).isNotNull();
        assertThat(thrown.getMessage()).contains("negative");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("100000.00");
        assertThat(debtRepository.findById(debtId).orElseThrow().getPrincipalRemaining())
                .isEqualByComparingTo("100000.00");
    }

    @Test
    @DisplayName("store credit held while money is still owed is rejected (D6)")
    void creditWhileOwingIsRejected() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        DebtLedgerInvariantException thrown = catchThrowableOfType(
                DebtLedgerInvariantException.class,
                () -> transactions.execute(status -> {
                    Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
                    return ledgerService.append(LedgerEntryCommand.payment(locked, bd("0.00"),
                            bd("0.00"), bd("70000.00"), null, DUE.atStartOfDay(), "surplus"));
                }));

        assertThat(thrown).isNotNull();
        assertThat(thrown.getMessage()).contains("debt_prepaid");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("zero principal with interest still owed stays OPEN, and a forced SETTLED is caught (D18)")
    void settledNeedsBothRemaindersAtZero() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrueInterest(customerId, debtId, "45000.00");

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.reduceForReturn(bd("1000000.00"));
            return ledgerService.append(LedgerEntryCommand.returnCredit(locked, debt,
                    bd("1000000.00"), null, DUE.atStartOfDay(), "full return"));
        });

        // D18: the goods came back, the interest did not go away, the debt is still collectable
        assertThat(debtRepository.findById(debtId).orElseThrow().getStatus())
                .isEqualTo(DebtStatus.OPEN);
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("45000.00");

        // Force the forbidden state behind the service's back; the next write must refuse it.
        jdbc.update("UPDATE customer_debts SET status = 'SETTLED' WHERE id = ?", debtId);

        DebtLedgerInvariantException thrown = catchThrowableOfType(
                DebtLedgerInvariantException.class,
                () -> transactions.execute(status -> {
                    Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
                    CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
                    return ledgerService.append(LedgerEntryCommand.interestAccrued(locked, debt,
                            bd("0.00"), bd("2.00"), 0, DUE.atStartOfDay(), "no-op accrual"));
                }));

        assertThat(thrown).isNotNull();
        assertThat(thrown.getCode()).isEqualTo("DEBT_LEDGER_INVARIANT");
    }

    @Test
    @DisplayName("reconcile reports a divergence seeded directly in SQL, and repairs nothing")
    void reconcileReportsSqlSeededDivergence() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        jdbc.update("UPDATE customers SET debt_principal = debt_principal - 100000 WHERE id = ?",
                customerId);

        BalanceComparison comparison = reconcileService.compareCustomer(customerId);
        assertThat(comparison.diverged()).isTrue();
        assertThat(comparison.cachedPrincipal()).isEqualByComparingTo("900000.00");
        assertThat(comparison.projectedPrincipal()).isEqualByComparingTo("1000000.00");

        assertThat(allDivergences())
                .anyMatch(c -> customerId.equals(c.customerId()));
        // read-only: the cache is still wrong afterwards, so the bug stays visible
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("900000.00");
    }

    @Test
    @DisplayName("a healthy customer reports no divergence")
    void healthyCustomerReconciles() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        BalanceComparison comparison = reconcileService.compareCustomer(customerId);

        assertThat(comparison.diverged()).isFalse();
        assertThat(comparison.cachedBalance()).isEqualByComparingTo("1000000.00");
        assertThat(comparison.projectedBalance()).isEqualByComparingTo("1000000.00");
    }

    @Test
    @DisplayName("no write path can change or remove a ledger row once written")
    void ledgerRowsAreImmutable() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);
        Long entryId = ledgerRepository.findFirstByCustomerIdOrderByIdDesc(customerId)
                .orElseThrow().getId();

        // Hibernate maps every ledger column updatable=false, so re-saving is a no-op …
        transactions.execute(status -> ledgerRepository.save(
                ledgerRepository.findById(entryId).orElseThrow()));

        assertThat(jdbc.queryForObject("SELECT amount FROM customer_debt_ledger WHERE id = ?",
                BigDecimal.class, entryId)).isEqualByComparingTo("1000000.00");
        // … and nothing in the API offers a way to try: no delete, no bulk update, no setter
        assertThat(methodNamesOf(DebtLedgerRepository.class))
                .noneMatch(name -> name.startsWith("delete") || name.startsWith("remove"));
        assertThat(methodNamesOf(DebtLedgerEntry.class)).noneMatch(name -> name.startsWith("set"));
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private void accrueInterest(Long customerId, Long debtId, String interest) {
        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.accrueInterest(bd(interest), LocalDate.of(2026, 2, 28));
            return ledgerService.append(LedgerEntryCommand.interestAccrued(locked, debt,
                    bd(interest), bd("2.00"), 28, DUE.atStartOfDay(), null));
        });
    }

    private static List<String> methodNamesOf(Class<?> type) {
        return Arrays.stream(type.getMethods()).map(Method::getName).toList();
    }
}
