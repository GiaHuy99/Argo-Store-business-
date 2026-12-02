package com.agrostore.debt.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * DEBT-08: the debt side of a return. A return on a sale that still carries debt pays that
 * debt down <b>before</b> any cash leaves the drawer, and only ever its principal.
 *
 * <p>D18 is the whole point of this service: goods and interest are separate ledgers and
 * never cancel each other. {@code RETURN_CREDIT} moves {@code principal_delta} only; no code
 * path here reads or writes {@code interest_remaining} or {@code interest_accrued} to change
 * them, and there is no {@code INTEREST_CANCELLED} entry type to write.
 */
public interface IDebtReturnService {

    /**
     * Applies a refund to the sale's debt inside the caller's transaction: reduces principal
     * by at most what that sale's debt still owes, writes one {@code RETURN_CREDIT} entry and
     * leaves the remainder as cash.
     *
     * @param occurredAt when the return happened, for the ledger entry
     */
    ReturnDebtEffect applyReturnCredit(Long saleId, Long returnId, BigDecimal refundAmount,
                                       LocalDateTime occurredAt);

    /**
     * What an already-recorded return did to the debt: read back from the {@code RETURN_CREDIT}
     * entry it wrote, never recomputed.
     */
    ReturnDebtEffect describe(Long returnId, Long saleId, BigDecimal refundAmount);

    /**
     * HIGH-4: the same for a whole page, in two queries for the page instead of two per row.
     * {@code ReturnServiceImpl.search} calls {@code describe} for every row it returns, so a
     * 200-row page used to run 400+ queries.
     *
     * @return the effect per {@code returnId}; a return with no {@code RETURN_CREDIT} entry
     *         maps to "the whole refund was cash", exactly as {@link #describe} answers
     */
    Map<Long, ReturnDebtEffect> describeAll(List<ReturnRef> returns);

    /** One row of a returns page: what {@link #describeAll} needs to answer for it. */
    record ReturnRef(Long returnId, Long saleId, BigDecimal refundAmount) {
    }

    /**
     * @param debtReduced       principal taken off that sale's debt (never interest, D18)
     * @param cashRefund        {@code refundAmount − debtReduced}
     * @param interestStillOwed the debt's {@code interest_remaining} after the return —
     *                          unchanged by it, surfaced so the counter does not tell the
     *                          customer they are clear while interest is still owed
     */
    record ReturnDebtEffect(BigDecimal debtReduced, BigDecimal cashRefund,
                            BigDecimal interestStillOwed) {
    }
}
