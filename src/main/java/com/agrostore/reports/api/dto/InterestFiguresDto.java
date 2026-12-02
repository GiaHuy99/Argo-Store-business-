package com.agrostore.reports.api.dto;

import java.math.BigDecimal;

/**
 * The five interest figures of TRD §6.2 (FIN-03).
 *
 * @param accrued            interest charged in the period (ledger {@code INTEREST_ACCRUED})
 * @param collected          interest received in the period, reversals subtracted
 * @param writtenOff         interest given up by write-offs in the period
 * @param waived             {@code interest_forgone} of non-revoked waivers overlapping the period
 * @param graceDaysGranted   free days given on debts opened in the period
 * @param graceValueEstimate what those days would have earned — an estimate, because
 *                           {@code customer_debts} stores no rate and the principal moves
 * @param isEstimate         always {@code true} for {@code graceValueEstimate}; the UI must show
 *                           a visible marker (PRD FIN-03)
 * @param receivable         {@code accrued − collected − writtenOff} over <em>all time</em>, not
 *                           the period: interest accrued last month and paid this month would
 *                           otherwise look outstanding
 */
public record InterestFiguresDto(
        BigDecimal accrued,
        BigDecimal collected,
        BigDecimal writtenOff,
        BigDecimal waived,
        long graceDaysGranted,
        BigDecimal graceValueEstimate,
        boolean isEstimate,
        BigDecimal receivable) {
}
