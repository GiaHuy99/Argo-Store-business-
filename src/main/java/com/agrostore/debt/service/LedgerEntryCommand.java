package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtRefType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One money event handed to {@link IDebtLedgerService#append}. The deltas are signed and
 * describe what already happened to {@code customer_debts} in this transaction; the service
 * derives {@code amount} and {@code balance_after} from them, so no caller can invent either.
 *
 * @param customer       the customer, already locked PESSIMISTIC_WRITE (D12)
 * @param debt           the debt this event belongs to; {@code null} for a pure prepayment event
 * @param prepaidDelta   {@code +} stores credit, {@code -} spends it
 */
public record LedgerEntryCommand(
        Customer customer,
        CustomerDebt debt,
        DebtEntryType entryType,
        BigDecimal principalDelta,
        BigDecimal interestDelta,
        BigDecimal prepaidDelta,
        DebtRefType refType,
        Long refId,
        BigDecimal rateApplied,
        Integer daysAccrued,
        LocalDateTime occurredAt,
        String note) {

    public LedgerEntryCommand {
        if (customer == null) {
            throw new IllegalArgumentException("A ledger entry always belongs to a customer");
        }
        if (entryType == null) {
            throw new IllegalArgumentException("A ledger entry always has a type");
        }
        principalDelta = Money.of(principalDelta);
        interestDelta = Money.of(interestDelta);
        prepaidDelta = Money.of(prepaidDelta);
    }

    /** Signed: {@code +} increases what the customer owes. Spending credit owes more, hence the minus. */
    public BigDecimal amount() {
        return Money.of(principalDelta.add(interestDelta).subtract(prepaidDelta));
    }

    // ── Builders for the entry types written in steps 4-7 ──────────────────────

    public static LedgerEntryCommand saleDebt(Customer customer, CustomerDebt debt, BigDecimal principal,
                                              Long saleId, LocalDateTime occurredAt, String note) {
        return new LedgerEntryCommand(customer, debt, DebtEntryType.SALE_DEBT, principal,
                Money.ZERO, Money.ZERO, DebtRefType.SALE, saleId, null, null, occurredAt, note);
    }

    /** D17: store credit spent by a sale, a separate entry from the SALE_DEBT one. */
    public static LedgerEntryCommand prepaidApplied(Customer customer, BigDecimal applied, Long saleId,
                                                    LocalDateTime occurredAt, String note) {
        return new LedgerEntryCommand(customer, null, DebtEntryType.PREPAID_APPLIED, Money.ZERO,
                Money.ZERO, Money.of(applied).negate(), DebtRefType.SALE, saleId, null, null,
                occurredAt, note);
    }

    public static LedgerEntryCommand openingBalance(Customer customer, CustomerDebt debt,
                                                    BigDecimal principal, LocalDateTime occurredAt,
                                                    String note) {
        return openingBalance(customer, debt, principal, Money.ZERO, occurredAt, note);
    }

    /**
     * HIGH-1 / D17: an opening balance entered for a customer who still holds store credit
     * spends that credit against the new debt in the same event, exactly as a sale does. The
     * principal delta is therefore what is left owed and the prepaid delta is what was spent,
     * so {@link #amount()} is still the full opening balance the operator typed and D6
     * ("credit can exist only while nothing is owed") holds by construction.
     */
    public static LedgerEntryCommand openingBalance(Customer customer, CustomerDebt debt,
                                                    BigDecimal principal, BigDecimal prepaidApplied,
                                                    LocalDateTime occurredAt, String note) {
        BigDecimal applied = Money.of(prepaidApplied);
        return new LedgerEntryCommand(customer, debt, DebtEntryType.OPENING_BALANCE,
                Money.of(Money.of(principal).subtract(applied)),
                Money.ZERO, applied.negate(), DebtRefType.ADJUSTMENT_DOC, null, null, null,
                occurredAt, note);
    }

    public static LedgerEntryCommand interestAccrued(Customer customer, CustomerDebt debt,
                                                     BigDecimal interest, BigDecimal rateApplied,
                                                     int daysAccrued, LocalDateTime occurredAt,
                                                     String note) {
        return new LedgerEntryCommand(customer, debt, DebtEntryType.INTEREST_ACCRUED, Money.ZERO,
                interest, Money.ZERO, null, null, rateApplied, daysAccrued, occurredAt, note);
    }

    public static LedgerEntryCommand payment(Customer customer, BigDecimal principalPaid,
                                             BigDecimal interestPaid, BigDecimal prepaidStored,
                                             Long paymentId, LocalDateTime occurredAt, String note) {
        return new LedgerEntryCommand(customer, null, DebtEntryType.PAYMENT,
                Money.of(principalPaid).negate(), Money.of(interestPaid).negate(),
                Money.of(prepaidStored), DebtRefType.PAYMENT, paymentId, null, null, occurredAt, note);
    }

    public static LedgerEntryCommand paymentReversal(Customer customer, BigDecimal principalRestored,
                                                     BigDecimal interestRestored, BigDecimal prepaidRemoved,
                                                     Long reversalPaymentId, LocalDateTime occurredAt,
                                                     String note) {
        return paymentReversal(customer, principalRestored, interestRestored, prepaidRemoved,
                Money.ZERO, Money.ZERO, reversalPaymentId, occurredAt, note);
    }

    /**
     * HIGH-1 / D17: the customer may still hold store credit that this receipt did not create
     * (another payment's surplus). Putting the debt back while that credit sits untouched would
     * break D6, so the reversal spends the leftover credit on the debt it just restored, in the
     * same event: {@code principalFromCredit} / {@code interestFromCredit} are the parts of the
     * restored remainders the credit immediately paid again.
     *
     * <p>{@link #amount()} is unchanged by this — it is still exactly the receipt being undone
     * ({@code principalRestored + interestRestored + prepaidRemoved}) — so the statement and
     * FIN-03 totals do not move.
     */
    public static LedgerEntryCommand paymentReversal(Customer customer, BigDecimal principalRestored,
                                                     BigDecimal interestRestored, BigDecimal prepaidRemoved,
                                                     BigDecimal principalFromCredit,
                                                     BigDecimal interestFromCredit,
                                                     Long reversalPaymentId, LocalDateTime occurredAt,
                                                     String note) {
        BigDecimal fromCredit = Money.of(Money.of(principalFromCredit).add(interestFromCredit));
        return new LedgerEntryCommand(customer, null, DebtEntryType.PAYMENT_REVERSAL,
                Money.of(Money.of(principalRestored).subtract(Money.of(principalFromCredit))),
                Money.of(Money.of(interestRestored).subtract(Money.of(interestFromCredit))),
                Money.of(Money.of(prepaidRemoved).add(fromCredit)).negate(),
                DebtRefType.PAYMENT, reversalPaymentId, null, null, occurredAt, note);
    }

    /** DEBT-08: principal only. There is no interest delta here, ever (D18). */
    public static LedgerEntryCommand returnCredit(Customer customer, CustomerDebt debt,
                                                  BigDecimal principalReduced, Long returnId,
                                                  LocalDateTime occurredAt, String note) {
        return new LedgerEntryCommand(customer, debt, DebtEntryType.RETURN_CREDIT,
                Money.of(principalReduced).negate(), Money.ZERO, Money.ZERO,
                DebtRefType.RETURN, returnId, null, null, occurredAt, note);
    }

    /** DEBT-12: the only path that removes money owed without money arriving. */
    public static LedgerEntryCommand writeOff(Customer customer, CustomerDebt debt,
                                              BigDecimal principalForgiven, BigDecimal interestForgiven,
                                              LocalDateTime occurredAt, String reason) {
        return new LedgerEntryCommand(customer, debt, DebtEntryType.WRITE_OFF,
                Money.of(principalForgiven).negate(), Money.of(interestForgiven).negate(),
                Money.ZERO, DebtRefType.ADJUSTMENT_DOC, null, null, null, occurredAt, reason);
    }
}
