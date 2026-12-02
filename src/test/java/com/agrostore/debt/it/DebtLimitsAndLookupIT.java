package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.exception.InvalidPaymentAmountException;
import com.agrostore.debt.exception.InvalidWaiverException;
import com.agrostore.debt.service.IDebtQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HIGH-S5, MEDIUM-S7, MEDIUM-12 and MEDIUM-8.
 *
 * <ul>
 *   <li><b>HIGH-S5</b> — {@code allowPrepayment: true} with no open debt turned the whole
 *       amount into store credit, up to 999 999 999 999.99 ₫ in one request, which D17 then
 *       spends automatically on the customer's next sale. {@code @Digits} stops an overflow,
 *       not an absurdity, so there is now a configurable ceiling on both the receipt and the
 *       resulting credit balance.</li>
 *   <li><b>MEDIUM-S7</b> — {@code ?q=%} matched every customer and a 1-character query was a
 *       full scan; LIKE metacharacters are escaped and the minimum length is enforced server
 *       side, not only by the frontend debounce.</li>
 *   <li><b>MEDIUM-12</b> — a {@code dueDate} before {@code openedOn} silently stored
 *       {@code grace_days_granted = 0} and a due date already in the past.</li>
 *   <li><b>MEDIUM-8</b> — {@code payment_ref} was 8 hex characters of a UUID behind a UNIQUE
 *       constraint, i.e. ~1 % collision probability at ~10 000 receipts, surfacing as a 500.</li>
 * </ul>
 */
class DebtLimitsAndLookupIT extends DebtIntegrationTestBase {

    @Autowired IDebtQueryService queryService;

    private static final LocalDate OPENED = LocalDate.of(2026, 1, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 1, 31);

    // ── HIGH-S5 ───────────────────────────────────────────────────────────────

    @Test
    @DisplayName("HIGH-S5: one request cannot mint unbounded store credit")
    void aSinglePaymentIsCapped() {
        Long customerId = customer(0, "2.00");

        assertThatThrownBy(() -> pay(customerId, "999999999999.99", true))
                .isInstanceOf(InvalidPaymentAmountException.class)
                .hasFieldOrPropertyWithValue("code", "INVALID_PAYMENT_AMOUNT");

        // Nothing was written: no receipt, no credit, no ledger entry.
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
        assertThat(ledgerRepository.countByCustomerId(customerId)).isZero();
    }

    @Test
    @DisplayName("HIGH-S5: the credit balance a customer may hold is capped too, across several receipts")
    void theResultingCreditIsCapped() {
        Long customerId = customer(0, "2.00");

        // Inside both ceilings (default: 500 000 000 per receipt, 100 000 000 of credit).
        pay(customerId, "60000000.00", true);
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("60000000.00");

        // A second legal receipt whose surplus would push the balance over the ceiling is
        // refused — the cap is on the balance, not only on one request.
        assertThatThrownBy(() -> pay(customerId, "60000000.00", true))
                .isInstanceOf(InvalidPaymentAmountException.class)
                .hasFieldOrPropertyWithValue("code", "INVALID_PAYMENT_AMOUNT");
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("60000000.00");
    }

    @Test
    @DisplayName("an ordinary repayment is untouched by the ceilings")
    void anOrdinaryPaymentStillWorks() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        assertThat(pay(customerId, "400000.00", false).principalPaid())
                .isEqualByComparingTo("400000.00");
    }

    // ── MEDIUM-8 ──────────────────────────────────────────────────────────────

    @Test
    @DisplayName("MEDIUM-8: a payment_ref carries its day, so the random part only has to be unique within it")
    void thePaymentRefIsScopedToItsDay() {
        Long customerId = customer(0, "2.00");
        openingBalance(customerId, "1000000.00", OPENED, DUE);

        String ref = pay(customerId, "1000.00", false).paymentRef();

        assertThat(ref).startsWith("PAY-");
        assertThat(ref).matches("PAY-\\d{6}-[0-9A-F]{8}");
    }

    // ── MEDIUM-12 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("MEDIUM-12: an opening balance whose dueDate precedes openedOn is refused")
    void aDueDateBeforeOpenedOnIsRefused() {
        Long customerId = customer(30, "2.00");
        LocalDate openedOn = LocalDate.now().minusDays(10);

        assertThatThrownBy(() -> openingBalanceService.create(customerId,
                new OpeningBalanceRequest(new BigDecimal("100000.00"), openedOn,
                        openedOn.minusDays(1), null), key()))
                .isInstanceOf(InvalidWaiverException.class);

        assertThat(ledgerRepository.countByCustomerId(customerId)).isZero();

        // openedOn itself is still a legal due date (grace of zero days).
        assertThat(openingBalanceService.create(customerId,
                new OpeningBalanceRequest(new BigDecimal("100000.00"), openedOn, openedOn, null),
                key()).body().graceDaysGranted()).isZero();
    }

    // ── MEDIUM-S7 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("MEDIUM-S7: a LIKE wildcard is a literal, not 'every customer in the book'")
    void lookupWildcardsAreLiterals() {
        Long customerId = customer(0, "2.00");
        String name = customerRepository.findById(customerId).orElseThrow().getFullName();

        // The real name still matches, so the lookup works.
        assertThat(queryService.lookup(name, 10)).extracting("customerId").contains(customerId);

        // "%" and "_%" used to match everyone; now they match only a literal occurrence.
        assertThat(queryService.lookup("%", 10)).isEmpty();
        assertThat(queryService.lookup("%%", 10)).isEmpty();
        assertThat(queryService.lookup("_%", 10)).isEmpty();
        assertThat(queryService.lookup("09________", 10)).isEmpty();
    }

    @Test
    @DisplayName("MEDIUM-S7: a one-character query is refused server-side, not only debounced in the UI")
    void lookupHasAMinimumLength() {
        customer(0, "2.00");

        assertThat(queryService.lookup("I", 10)).isEmpty();
        assertThat(queryService.lookup(" ", 10)).isEmpty();
        assertThat(queryService.lookup(null, 10)).isEmpty();
        assertThat(queryService.lookup("IT", 10)).isNotEmpty();
    }

    @Test
    @DisplayName("MEDIUM-S7: the phone match is anchored, so it can use the index")
    void thePhoneMatchIsAnchored() {
        Long customerId = customer(0, "2.00");
        String phone = customerRepository.findById(customerId).orElseThrow().getPhone();

        assertThat(queryService.lookup(phone, 10)).extracting("customerId").contains(customerId);
        // A 9-digit prefix is specific enough to beat the 10-result cap in a shared container;
        // the point is that a prefix matches at all, and that it is a prefix.
        assertThat(queryService.lookup(phone.substring(0, 9), 10))
                .extracting("customerId").contains(customerId);
        // A suffix no longer matches: an anchored prefix is what an index can serve.
        assertThat(queryService.lookup(phone.substring(5), 10))
                .extracting("customerId").doesNotContain(customerId);
    }
}
