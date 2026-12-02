package com.agrostore.debt.exception;

/**
 * HIGH-3: a read whose period or row count would be unbounded. {@code from}/{@code to} are
 * client-controlled on the DEBT-10 statement, and a customer two years in arrears carries one
 * {@code INTEREST_ACCRUED} entry per nightly run per debt, so {@code ?from=2000-01-01} is both
 * an unbounded query and an unbounded response. The caller is told to narrow the period rather
 * than being served a truncated statement that would not add up.
 */
public class DebtQueryTooBroadException extends DebtBusinessException {

    public DebtQueryTooBroadException(String message) {
        super(400, "DEBT_QUERY_TOO_BROAD", message);
    }
}
