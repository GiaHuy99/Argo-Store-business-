package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.persistence.DebtStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step 5 — DEBT-09: debt the customer already owed. Its interest clock starts at the
 * original date the operator entered, never at today (D7 / D8).
 */
class OpeningBalanceIT extends DebtIntegrationTestBase {

    @Test
    @DisplayName("an opening balance opens on the entered date, so its interest clock starts there")
    void interestClockStartsAtTheEnteredDate() {
        Long customerId = customer(0, "2.00");
        LocalDate originalDate = LocalDate.of(2026, 3, 1);

        CustomerDebtResponse debt = openingBalanceService.create(customerId,
                new OpeningBalanceRequest(bd("1500000.00"), originalDate, null, "sổ nợ cũ"),
                key()).body();

        assertThat(debt.originType()).isEqualTo(DebtOriginType.OPENING_BALANCE);
        assertThat(debt.originSaleId()).isNull();
        assertThat(debt.openedOn()).isEqualTo(originalDate);
        assertThat(debt.dueDate()).isEqualTo(originalDate);     // grace 0 → interest from the next day
        assertThat(debt.graceDaysGranted()).isZero();
        assertThat(debt.lastAccrualDate()).isNull();            // nothing accrued yet (D8)
        assertThat(debt.principalRemaining()).isEqualByComparingTo("1500000.00");
        assertThat(debt.interestAccrued()).isEqualByComparingTo("0.00");
        assertThat(debt.status()).isEqualTo(DebtStatus.OPEN);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1500000.00");

        DebtLedgerEntry entry = ledgerRepository.findFirstByCustomerIdOrderByIdDesc(customerId)
                .orElseThrow();
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.OPENING_BALANCE);
        assertThat(entry.getAmount()).isEqualByComparingTo("1500000.00");
        assertThat(entry.getOccurredAt().toLocalDate()).isEqualTo(originalDate);
        assertThat(entry.getNote()).isEqualTo("sổ nợ cũ");
    }

    @Test
    @DisplayName("the customer's grace days are applied once and snapshotted on the debt (D7)")
    void graceDaysSnapshotted() {
        Long customerId = customer(30, "2.00");
        LocalDate originalDate = LocalDate.of(2026, 3, 1);

        CustomerDebtResponse debt = openingBalanceService.create(customerId,
                new OpeningBalanceRequest(bd("800000.00"), originalDate, null, null), key()).body();

        assertThat(debt.dueDate()).isEqualTo(originalDate.plusDays(30));
        assertThat(debt.graceDaysGranted()).isEqualTo(30);
    }

    @Test
    @DisplayName("an explicit due date wins and records the free days actually given")
    void explicitDueDate() {
        Long customerId = customer(30, "2.00");
        LocalDate originalDate = LocalDate.of(2026, 3, 1);

        CustomerDebtResponse debt = openingBalanceService.create(customerId,
                new OpeningBalanceRequest(bd("800000.00"), originalDate,
                        originalDate.plusDays(10), null), key()).body();

        assertThat(debt.dueDate()).isEqualTo(originalDate.plusDays(10));
        assertThat(debt.graceDaysGranted()).isEqualTo(10);
    }

    @Test
    @DisplayName("an opening balance takes part in FIFO allocation like any other debt")
    void joinsFifo() {
        Long customerId = customer(0, "2.00");
        openingBalanceService.create(customerId, new OpeningBalanceRequest(bd("500000.00"),
                LocalDate.of(2026, 2, 1), null, null), key());
        openingBalanceService.create(customerId, new OpeningBalanceRequest(bd("700000.00"),
                LocalDate.of(2026, 3, 1), null, null), key());

        pay(customerId, "600000.00", false);

        assertThat(debtRepository.findByCustomerIdOrderByIdAsc(customerId))
                .extracting("status", "principalRemaining")
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(DebtStatus.SETTLED, bd("0.00")),
                        org.assertj.core.groups.Tuple.tuple(DebtStatus.OPEN, bd("600000.00")));
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("600000.00");
    }
}
