package com.agrostore.debt.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * DEBT-10 statement — {@code GET /api/v1/customers/{id}/debt/statement?from&to}. In event
 * order ({@code occurred_at}, then {@code id}), with the opening balance, a running balance
 * per line and the period totals.
 *
 * <p>HIGH-2: {@code openingBalance} is the signed sum of every entry that occurred before
 * {@code from}, and each line's {@code runningBalance} is that figure plus the amounts up to
 * and including the line. It is deliberately <em>not</em> the stored {@code balance_after},
 * which is the balance at insertion time and is monotonic in {@code id} only — and this module
 * back-dates {@code occurred_at} by design.
 *
 * <p>{@code closingBalance} is the last line's running balance, so
 * {@code openingBalance + saleDebt + interestAccrued + openingBalanceDebt
 * − payments − writeOffs − returnCredits ± prepaid} closes exactly.
 */
public record DebtStatementResponse(
        Long customerId,
        String customerName,
        LocalDate from,
        LocalDate to,
        BigDecimal openingBalance,
        BigDecimal closingBalance,
        BigDecimal totalSaleDebt,
        BigDecimal totalOpeningBalance,
        BigDecimal totalInterestAccrued,
        BigDecimal totalPayments,
        BigDecimal totalWriteOff,
        BigDecimal totalReturnCredit,
        BigDecimal totalPrepaidApplied,
        List<DebtStatementLineResponse> lines
) {

    /** One ledger entry plus the balance after it inside the statement's own running sum. */
    public record DebtStatementLineResponse(DebtLedgerEntryResponse entry,
                                            BigDecimal runningBalance) {
    }
}
