package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HIGH-1 (backend review): a reversal — and an opening balance — used to answer 500
 * {@code DEBT_LEDGER_INVARIANT} whenever the customer still held store credit that the
 * reversed receipt had not created. The {@code PREPAID_ALREADY_CONSUMED} guard checked only
 * that <em>enough</em> credit was present, never what would be left over afterwards, so
 * putting the debt back while that leftover sat untouched broke D6 ("credit can exist only
 * while nothing is owed") and rolled the whole transaction back. The operator could never undo
 * a receipt while any credit existed.
 *
 * <p>The fix follows D17: the leftover credit is spent on the debt in the same transaction and
 * under the same customer lock, exactly as a sale spends it. These are the three reproductions
 * the review gives, asserted on the resulting balances, the ledger entries and the invariants.
 */
class StoreCreditAgainstRestoredDebtIT extends DebtIntegrationTestBase {

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    private List<DebtLedgerEntry> ledger(Long customerId) {
        return ledgerRepository.findByCustomerIdOrderByIdAsc(customerId);
    }

    private DebtLedgerEntry lastEntry(Long customerId) {
        return ledgerRepository.findFirstByCustomerIdOrderByIdDesc(customerId).orElseThrow();
    }

    @Test
    @DisplayName("reproduction 1: a receipt can be reversed while credit from a *different* payment is held")
    void reversalWithCreditFromAnotherPayment() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        DebtPaymentResponse p1 = pay(customerId, "400000.00", false);   // 600 000 left
        pay(customerId, "600000.00", false);                            // settles the debt
        pay(customerId, "100000.00", true);                             // 100 000 credit (D10)
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("100000.00");

        DebtPaymentResponse reversal = paymentService.reverse(p1.id(),
                new ReversePaymentRequest("thu nhầm"), key()).body();

        // 400 000 of principal came back and the 100 000 of credit immediately paid part of it.
        assertThat(reversal.isReversal()).isTrue();
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("300000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");

        // One PAYMENT_REVERSAL entry, and its amount is still exactly the receipt undone —
        // the credit it spent shows as the prepaid delta, so no total moves (D16).
        DebtLedgerEntry entry = lastEntry(customerId);
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.PAYMENT_REVERSAL);
        assertThat(entry.getAmount()).isEqualByComparingTo("400000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("300000.00");
        assertThat(entry.getPrepaidDelta()).isEqualByComparingTo("-100000.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("300000.00");

        // D4: nothing was edited — every earlier entry is still there, in order.
        assertThat(ledger(customerId)).extracting(DebtLedgerEntry::getEntryType)
                .containsExactly(DebtEntryType.OPENING_BALANCE, DebtEntryType.PAYMENT,
                        DebtEntryType.PAYMENT, DebtEntryType.PAYMENT,
                        DebtEntryType.PAYMENT_REVERSAL);
        assertThat(compareCustomer(customerId)).isNotNull();
    }

    @Test
    @DisplayName("reproduction 2: the reversal's own surplus goes back, a second payment's surplus stays and pays the debt")
    void reversalWithItsOwnSurplusAndAnother() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        // P1 overpays: 1 000 000 of principal + 70 000 of surplus credit.
        DebtPaymentResponse p1 = pay(customerId, "1070000.00", true);
        // P2 is pure surplus on a customer who owes nothing: another 30 000 of credit.
        pay(customerId, "30000.00", true);
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("100000.00");

        paymentService.reverse(p1.id(), new ReversePaymentRequest("thu nhầm"), key());

        // P1's own 70 000 is clawed back; the 1 000 000 of principal returns and P2's 30 000
        // immediately pays part of it.
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("970000.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");

        DebtLedgerEntry entry = lastEntry(customerId);
        assertThat(entry.getAmount()).isEqualByComparingTo("1070000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("970000.00");
        assertThat(entry.getPrepaidDelta()).isEqualByComparingTo("-100000.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("970000.00");
    }

    @Test
    @DisplayName("reproduction 3: an opening balance for a customer holding store credit spends it (D17), not a 500")
    void openingBalanceSpendsStoreCredit() {
        Long customerId = customer(0, "2.00");
        storeCredit(customerId, "200000.00");

        CustomerDebtResponse debt = openingBalanceService.create(customerId,
                new OpeningBalanceRequest(new BigDecimal("500000.00"), OPENED, DUE,
                        "Nợ cũ ghi sổ tay"), key()).body();

        // The debt row still records the 500 000 the operator typed; 200 000 of it is already
        // paid by the credit, so 300 000 remains — exactly what a credit sale would do.
        assertThat(debt.principalAmount()).isEqualByComparingTo("500000.00");
        assertThat(debt.principalRemaining()).isEqualByComparingTo("300000.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("300000.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");

        DebtLedgerEntry entry = lastEntry(customerId);
        assertThat(entry.getEntryType()).isEqualTo(DebtEntryType.OPENING_BALANCE);
        assertThat(entry.getAmount()).isEqualByComparingTo("500000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("300000.00");
        assertThat(entry.getPrepaidDelta()).isEqualByComparingTo("-200000.00");
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("300000.00");
    }

    @Test
    @DisplayName("credit larger than the debt it meets: the debt is cleared and the rest stays as credit")
    void leftoverCreditSurvivesTheReversal() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "100000.00", OPENED, DUE);

        DebtPaymentResponse p1 = pay(customerId, "100000.00", false);  // settles
        pay(customerId, "500000.00", true);                            // 500 000 credit

        paymentService.reverse(p1.id(), new ReversePaymentRequest("thu nhầm"), key());

        // 100 000 of principal came back, the credit paid it in full, 400 000 is still credit.
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("400000.00");
        assertThat(lastEntry(customerId).getPrincipalDelta()).isEqualByComparingTo("0.00");
        assertThat(lastEntry(customerId).getPrepaidDelta()).isEqualByComparingTo("-100000.00");
    }

    private com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison compareCustomer(
            Long customerId) {
        var comparison = reconcileService.compareCustomer(customerId);
        assertThat(comparison.diverged()).isFalse();
        return comparison;
    }
}
