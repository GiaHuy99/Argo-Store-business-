package com.agrostore.debt.service;

import com.agrostore.debt.api.dto.CreditCheckResponse;
import com.agrostore.debt.persistence.PaymentMethod;
import com.agrostore.inventory.persistence.SaleTransaction;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DEBT-01 / DEBT-05: the debt side of a sale. Called by the inventory sale service from
 * inside its own transaction, <em>after</em> the product rows are locked (D12) and after
 * {@code setTotals()}, because every figure here derives from the sale total (D16).
 */
public interface ISaleDebtService {

    /**
     * Resolves and locks the customer, spends store credit, validates the payment and the
     * credit limit, writes the {@code PREPAID_APPLIED} and {@code SALE_DEBT} ledger entries
     * and the {@code customer_debts} row, and finally calls
     * {@link SaleTransaction#settle} so the sale row records the outcome.
     *
     * <p>Validation order (contracts §F): customer resolves (404) → store credit applied →
     * {@code amountPaid <= total - prepaidApplied} (400 {@code INVALID_PAYMENT_AMOUNT}) →
     * a debt needs a customer (400 {@code CUSTOMER_REQUIRED_FOR_CREDIT}) → an exceeded
     * credit limit needs a reason (400 {@code CREDIT_OVERRIDE_REASON_REQUIRED}).
     *
     * @param amountPaid {@code null} means "paid in full"
     * @param dueDate    {@code null} means sale date + the customer's grace days (D7)
     */
    void settleSale(SaleTransaction sale, Long customerId, BigDecimal amountPaid,
                    PaymentMethod paymentMethod, LocalDate dueDate, String creditOverrideReason);

    /** DEBT-05 preview block; {@code null} when no customer was selected. Never throws for an exceeded limit. */
    CreditCheckResponse creditCheck(Long customerId, BigDecimal totalAmount);
}
