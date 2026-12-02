package com.agrostore.debt.config;

import com.agrostore.debt.domain.Money;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * HIGH-S5 / HIGH-3: the server-side ceilings a single request may not cross.
 *
 * <p>{@code @Digits(integer = 12, fraction = 2)} matches {@code NUMERIC(14,2)} exactly, so it
 * stops an overflow — but it still allows one request to mint 999,999,999,999.99 ₫ of
 * spendable store credit, which D17 then spends automatically on the customer's next sale.
 * A village agro-store knows its order of magnitude, so the real ceiling lives here and is
 * configurable per shop without a rebuild.
 *
 * @param maxPaymentAmount  the largest single receipt the shop accepts (VND)
 * @param maxStoreCredit    the largest store-credit balance one customer may hold (VND)
 * @param maxStatementDays  the longest period {@code GET /debt/statement} will compute
 * @param maxStatementLines the most ledger lines one statement may return
 * @param maxDebtRows       the most debt rows {@code GET /customers/{id}/debts} will return
 * @param maxReconcileRows  the most customers one {@code GET /debt/reconcile} run will compare
 * @param maxAllScopeWriteOffCustomers how many customers a backdated {@code scope=ALL} waiver
 *                                     may write off in one transaction (HIGH-S3 / MEDIUM-5)
 */
@ConfigurationProperties(prefix = "agrostore.debt")
public record DebtLimitsProperties(
        BigDecimal maxPaymentAmount,
        BigDecimal maxStoreCredit,
        Integer maxStatementDays,
        Integer maxStatementLines,
        Integer maxDebtRows,
        Integer maxReconcileRows,
        Integer maxAllScopeWriteOffCustomers
) {

    private static final BigDecimal DEFAULT_MAX_PAYMENT = new BigDecimal("500000000.00");
    private static final BigDecimal DEFAULT_MAX_STORE_CREDIT = new BigDecimal("100000000.00");
    private static final int DEFAULT_MAX_STATEMENT_DAYS = 366;
    private static final int DEFAULT_MAX_STATEMENT_LINES = 1000;
    private static final int DEFAULT_MAX_DEBT_ROWS = 500;
    private static final int DEFAULT_MAX_RECONCILE_ROWS = 500;
    private static final int DEFAULT_MAX_ALL_SCOPE_CUSTOMERS = 50;

    public DebtLimitsProperties {
        maxPaymentAmount = Money.of(maxPaymentAmount == null ? DEFAULT_MAX_PAYMENT : maxPaymentAmount);
        maxStoreCredit = Money.of(maxStoreCredit == null ? DEFAULT_MAX_STORE_CREDIT : maxStoreCredit);
        maxStatementDays = positiveOr(maxStatementDays, DEFAULT_MAX_STATEMENT_DAYS);
        maxStatementLines = positiveOr(maxStatementLines, DEFAULT_MAX_STATEMENT_LINES);
        maxDebtRows = positiveOr(maxDebtRows, DEFAULT_MAX_DEBT_ROWS);
        maxReconcileRows = positiveOr(maxReconcileRows, DEFAULT_MAX_RECONCILE_ROWS);
        maxAllScopeWriteOffCustomers = positiveOr(maxAllScopeWriteOffCustomers,
                DEFAULT_MAX_ALL_SCOPE_CUSTOMERS);
    }

    private static int positiveOr(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }
}
