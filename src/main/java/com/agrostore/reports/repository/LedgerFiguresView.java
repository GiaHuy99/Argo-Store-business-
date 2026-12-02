package com.agrostore.reports.repository;

import java.math.BigDecimal;

/**
 * Everything the report takes from {@code customer_debt_ledger}, by {@code occurred_at}.
 *
 * <p>Write-offs are read from the ledger entry, never from {@code customer_debts.status}:
 * {@code WRITTEN_OFF} is currently never written (TRD §6.7 item 2), and the money is in the
 * entry either way.
 */
public interface LedgerFiguresView {

    BigDecimal getInterestAccrued();

    BigDecimal getInterestWrittenOff();

    BigDecimal getPrincipalWrittenOff();

    BigDecimal getInterestAccruedAllTime();

    BigDecimal getInterestWrittenOffAllTime();
}
