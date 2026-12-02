package com.agrostore.debt.it;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.service.LedgerEntryCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step 3: {@code DebtLedgerServiceImpl.append} is the single writer of the ledger and of the
 * three {@code customers} caches. One test per entry type, each checking both the entry it
 * wrote and the caches it moved (D2, D5, D6).
 */
class DebtLedgerCacheIT extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    @Test
    @DisplayName("OPENING_BALANCE puts the principal into the cache and stamps balance_after")
    void openingBalanceEntry() {
        Long customerId = customer(0, "2.00");

        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);

        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
        DebtLedgerEntry entry = newestEntry(customerId);
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.OPENING_BALANCE);
        assertThat(entry.getAmount()).isEqualByComparingTo("1000000.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("1000000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("1000000.00");
        assertThat(debtRepository.findById(debtId).orElseThrow().getStatus())
                .isEqualTo(DebtStatus.OPEN);
    }

    @Test
    @DisplayName("INTEREST_ACCRUED moves only the interest cache and stores rate and days")
    void interestAccruedEntry() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.accrueInterest(bd("20000.00"), LocalDate.of(2026, 2, 28));
            return ledgerService.append(LedgerEntryCommand.interestAccrued(locked, debt,
                    bd("20000.00"), bd("2.00"), 28, LocalDate.of(2026, 2, 28).atStartOfDay(),
                    "February"));
        });

        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("20000.00");
        DebtLedgerEntry entry = newestEntry(customerId);
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.INTEREST_ACCRUED);
        assertThat(entry.getInterestDelta()).isEqualByComparingTo("20000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("0.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("1020000.00");
        assertThat(entry.getRateApplied()).isEqualByComparingTo("2.00");
        assertThat(entry.getDaysAccrued()).isEqualTo(28);
        assertThat(debtRepository.findById(debtId).orElseThrow().getLastAccrualDate())
                .isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test
    @DisplayName("PAYMENT reduces interest then principal and settles the debt (D18)")
    void paymentEntry() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(debtId, customerId, "20000.00");

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.applyInterestPayment(bd("20000.00"));
            debt.applyPrincipalPayment(bd("1000000.00"));
            return ledgerService.append(LedgerEntryCommand.payment(locked, bd("1000000.00"),
                    bd("20000.00"), bd("0.00"), null, DUE.atStartOfDay(), "paid in full"));
        });

        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        DebtLedgerEntry entry = newestEntry(customerId);
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.PAYMENT);
        assertThat(entry.getAmount()).isEqualByComparingTo("-1020000.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("0.00");
        assertThat(debtRepository.findById(debtId).orElseThrow().getStatus())
                .isEqualTo(DebtStatus.SETTLED);
        assertThat(cachedOverdueSince(customerId)).isNull();
    }

    @Test
    @DisplayName("a PAYMENT surplus becomes store credit, and PREPAID_APPLIED spends it (D17)")
    void prepaidStoredThenApplied() {
        Long customerId = customer(0, "2.00");

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            return ledgerService.append(LedgerEntryCommand.payment(locked, bd("0.00"), bd("0.00"),
                    bd("70000.00"), null, DUE.atStartOfDay(), "surplus confirmed"));
        });

        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("70000.00");
        assertThat(newestEntry(customerId).getPrepaidDelta()).isEqualByComparingTo("70000.00");
        // store credit is never shown as a negative balance in the summary, but the ledger
        // records the signed balance honestly (invariant 3 of TRD §5.8)
        assertThat(newestEntry(customerId).getBalanceAfter()).isEqualByComparingTo("-70000.00");

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            return ledgerService.append(LedgerEntryCommand.prepaidApplied(locked, bd("70000.00"),
                    null, DUE.atStartOfDay(), "spent on the next sale"));
        });

        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
        DebtLedgerEntry applied = newestEntry(customerId);
        assertThat(applied.getEntryType()).isEqualTo(DebtEntryType.PREPAID_APPLIED);
        assertThat(applied.getAmount()).isEqualByComparingTo("70000.00");
        assertThat(applied.getPrepaidDelta()).isEqualByComparingTo("-70000.00");
        assertThat(applied.getBalanceAfter()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("RETURN_CREDIT reduces principal only and leaves interest owed (D18)")
    void returnCreditNeverTouchesInterest() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(debtId, customerId, "45000.00");

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.reduceForReturn(bd("1000000.00"));
            return ledgerService.append(LedgerEntryCommand.returnCredit(locked, debt,
                    bd("1000000.00"), null, DUE.atStartOfDay(), "full return"));
        });

        CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("45000.00");
        assertThat(debt.getInterestAccrued()).isEqualByComparingTo("45000.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("45000.00");
        assertThat(newestEntry(customerId).getInterestDelta()).isEqualByComparingTo("0.00");
        assertThat(entryTypes(customerId)).doesNotContain(DebtEntryType.WRITE_OFF);
    }

    @Test
    @DisplayName("WRITE_OFF is the only path that removes interest without money (DEBT-12)")
    void writeOffEntry() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(debtId, customerId, "45000.00");

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.forgiveInterest(bd("45000.00"));
            return ledgerService.append(LedgerEntryCommand.writeOff(locked, debt, bd("0.00"),
                    bd("45000.00"), DUE.atStartOfDay(), "crop failure"));
        });

        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
        DebtLedgerEntry entry = newestEntry(customerId);
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.WRITE_OFF);
        assertThat(entry.getInterestDelta()).isEqualByComparingTo("-45000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("0.00");
        assertThat(entry.getNote()).isEqualTo("crop failure");
    }

    @Test
    @DisplayName("PAYMENT_REVERSAL restores exactly what was taken and re-opens the debt")
    void paymentReversalEntry() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(debtId, customerId, "20000.00");
        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.applyInterestPayment(bd("20000.00"));
            debt.applyPrincipalPayment(bd("1000000.00"));
            return ledgerService.append(LedgerEntryCommand.payment(locked, bd("1000000.00"),
                    bd("20000.00"), bd("0.00"), null, DUE.atStartOfDay(), "paid"));
        });

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.restore(bd("20000.00"), bd("1000000.00"));
            return ledgerService.append(LedgerEntryCommand.paymentReversal(locked,
                    bd("1000000.00"), bd("20000.00"), bd("0.00"), null, DUE.atStartOfDay(),
                    "wrong customer"));
        });

        CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("1000000.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("20000.00");
        // D11: the watermark is NOT rewound — the days it looked settled are not back-charged
        assertThat(debt.getLastAccrualDate()).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("20000.00");
        assertThat(newestEntry(customerId).getAmount()).isEqualByComparingTo("1020000.00");
    }

    @Test
    @DisplayName("every entry carries the running balance, so the newest one is the live balance")
    void ledgerIsARunningBalance() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", OPENED, DUE);
        accrue(debtId, customerId, "20000.00");

        List<DebtLedgerEntry> entries = ledgerRepository.findByCustomerIdOrderByIdAsc(customerId);

        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).getBalanceAfter()).isEqualByComparingTo("1000000.00");
        assertThat(entries.get(1).getBalanceAfter()).isEqualByComparingTo("1020000.00");
        assertThat(entries.get(1).getBalanceAfter()).isEqualByComparingTo(
                cachedPrincipal(customerId).add(cachedInterest(customerId))
                        .subtract(cachedPrepaid(customerId)));
    }

    @Test
    @DisplayName("overdue_since is refreshed by every entry and cleared once nothing is overdue")
    void overdueSinceFollowsTheDebts() {
        Long customerId = customer(0, "2.00");
        Long debtId = openingBalance(customerId, "1000000.00", LocalDate.of(2020, 1, 1),
                LocalDate.of(2020, 1, 31));

        assertThat(cachedOverdueSince(customerId)).isEqualTo(LocalDate.of(2020, 1, 31));

        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.applyPrincipalPayment(bd("1000000.00"));
            return ledgerService.append(LedgerEntryCommand.payment(locked, bd("1000000.00"),
                    bd("0.00"), bd("0.00"), null, DUE.atStartOfDay(), "cleared"));
        });

        assertThat(cachedOverdueSince(customerId)).isNull();
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private void accrue(Long debtId, Long customerId, String interest) {
        transactions.execute(status -> {
            Customer locked = ledgerService.lockCustomerForDebtWrite(customerId);
            CustomerDebt debt = debtRepository.findById(debtId).orElseThrow();
            debt.accrueInterest(bd(interest), LocalDate.of(2026, 2, 28));
            return ledgerService.append(LedgerEntryCommand.interestAccrued(locked, debt,
                    bd(interest), bd("2.00"), 28, LocalDate.of(2026, 2, 28).atStartOfDay(), null));
        });
    }

    private DebtLedgerEntry newestEntry(Long customerId) {
        return ledgerRepository.findFirstByCustomerIdOrderByIdDesc(customerId).orElseThrow();
    }

    private List<DebtEntryType> entryTypes(Long customerId) {
        return ledgerRepository.findByCustomerIdOrderByIdAsc(customerId).stream()
                .map(DebtLedgerEntry::getEntryType)
                .toList();
    }
}
