package com.agrostore.reports.repository;

import com.agrostore.inventory.persistence.SaleTransaction;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * The accrued block, the five interest figures and the three loss lines of TRD §6.2 — one
 * native aggregate per document family (D-F2).
 *
 * <p>Three rules hold in every query here and each has a test in §6.6:
 * <ul>
 *   <li>cost comes only from {@code sale_line_items.cost_price_base};
 *       {@code products.avg_cost_price_base} is never read, so a closed period is reproducible;</li>
 *   <li>{@code SUM(ROUND(qty * cost, 2))} — rounded per line, then summed (§6.4);</li>
 *   <li>{@code TIMESTAMP} columns are compared against {@code [:start, :end)} with the bounds
 *       passed in from the injected {@code Clock}; no {@code CURDATE()}, no {@code NOW()}, and
 *       never {@code BETWEEN} on a bare date.</li>
 * </ul>
 *
 * <p>It extends the plain {@code Repository} marker over an existing entity only to get a Spring
 * Data proxy: the reports module owns no table and loads no entity. Every method returns a
 * projection or a scalar.
 */
public interface ProfitSummaryRepository extends Repository<SaleTransaction, Long> {

    /** Revenue and cost of goods for sales created in the period (any status: a returned sale is still a sale). */
    @Query(value = """
            SELECT COALESCE(SUM(li.subtotal), 0)                                      AS grossRevenue,
                   COALESCE(SUM(ROUND(li.cost_price_base, 2)), 0) AS grossCogs
            FROM sale_line_items li
            JOIN sale_transactions st ON st.id = li.sale_id
            WHERE st.created_at >= :start AND st.created_at < :end
            """, nativeQuery = true)
    AccruedSalesView sumAccruedSales(@Param("start") LocalDateTime start,
                                     @Param("end") LocalDateTime end);

    /** Refunds and reversed cost for returns recorded in the period. */
    @Query(value = """
            SELECT COALESCE(SUM(r.refund_amount), 0)                                   AS refunds,
                   COALESCE(SUM(ROUND(li.cost_price_base * r.base_qty_restored / NULLIF(li.base_qty_deducted, 0), 2)), 0) AS cogsReversed
            FROM sale_returns r
            JOIN sale_line_items li ON li.id = r.line_item_id
            WHERE r.returned_at >= :start AND r.returned_at < :end
            """, nativeQuery = true)
    ReturnedSalesView sumReturns(@Param("start") LocalDateTime start,
                                 @Param("end") LocalDateTime end);

    /**
     * {@code paid_on} is a {@code DATE}, so both ends are compared as dates — this is the one
     * place an inclusive comparison is correct, because there is no time-of-day to lose.
     */
    @Query(value = """
            SELECT COALESCE(SUM(CASE WHEN p.paid_on >= :from AND p.paid_on <= :to
                                     THEN CASE WHEN p.is_reversal THEN -p.interest_paid
                                               ELSE p.interest_paid END
                                     ELSE 0 END), 0) AS inPeriod,
                   COALESCE(SUM(CASE WHEN p.is_reversal THEN -p.interest_paid
                                     ELSE p.interest_paid END), 0) AS allTime
            FROM debt_payments p
            """, nativeQuery = true)
    InterestCollectedView sumInterestCollected(@Param("from") LocalDate from,
                                               @Param("to") LocalDate to);

    /** Accruals and write-offs, in the period and lifetime (the latter feeds {@code interest.receivable}). */
    @Query(value = """
            SELECT COALESCE(SUM(CASE WHEN l.entry_type = 'INTEREST_ACCRUED'
                                      AND l.occurred_at >= :start AND l.occurred_at < :end
                                     THEN l.interest_delta ELSE 0 END), 0)      AS interestAccrued,
                   COALESCE(SUM(CASE WHEN l.entry_type = 'WRITE_OFF'
                                      AND l.occurred_at >= :start AND l.occurred_at < :end
                                     THEN ABS(l.interest_delta) ELSE 0 END), 0) AS interestWrittenOff,
                   COALESCE(SUM(CASE WHEN l.entry_type = 'WRITE_OFF'
                                      AND l.occurred_at >= :start AND l.occurred_at < :end
                                     THEN ABS(l.principal_delta) ELSE 0 END), 0) AS principalWrittenOff,
                   COALESCE(SUM(CASE WHEN l.entry_type = 'INTEREST_ACCRUED'
                                     THEN l.interest_delta ELSE 0 END), 0)      AS interestAccruedAllTime,
                   COALESCE(SUM(CASE WHEN l.entry_type = 'WRITE_OFF'
                                     THEN ABS(l.interest_delta) ELSE 0 END), 0) AS interestWrittenOffAllTime
            FROM customer_debt_ledger l
            """, nativeQuery = true)
    LedgerFiguresView sumLedgerFigures(@Param("start") LocalDateTime start,
                                       @Param("end") LocalDateTime end);

    /** Interest forgone by waivers that overlap the period and have not been revoked. */
    @Query(value = """
            SELECT COALESCE(SUM(w.interest_forgone), 0)
            FROM debt_interest_waivers w
            WHERE w.revoked_on IS NULL AND w.from_date <= :to AND w.to_date >= :from
            """, nativeQuery = true)
    BigDecimal sumInterestWaived(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** {@code opened_on} is a {@code DATE} (the day the debt arose, DEBT-09). */
    @Query(value = """
            SELECT CAST(COALESCE(SUM(d.grace_days_granted), 0) AS SIGNED) AS graceDaysGranted,
                   COALESCE(SUM(ROUND(d.principal_amount * c.debt_interest_rate
                                      * d.grace_days_granted / 3000, 2)), 0) AS graceValueEstimate
            FROM customer_debts d
            JOIN customers c ON c.id = d.customer_id
            WHERE d.opened_on >= :from AND d.opened_on <= :to
            """, nativeQuery = true)
    GraceGrantedView sumGraceGranted(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * FIN-06: the 2 % shrinkage of a receipt is a loss of its own, by {@code received_at}. It is
     * deliberately not part of {@code netCogs} — invariant 7 asserts that it never leaks in.
     */
    @Query(value = """
            SELECT COALESCE(SUM(sr.shrinkage_cost), 0)
            FROM stock_receipts sr
            WHERE sr.received_at >= :start AND sr.received_at < :end
            """, nativeQuery = true)
    BigDecimal sumShrinkageCost(@Param("start") LocalDateTime start,
                                @Param("end") LocalDateTime end);

    /**
     * D-F5c, the <b>whole</b> realized column: one row per dated <b>cash event</b> of a sale, with
     * no ratio anywhere in the revenue. Realized revenue of a sale is the net cash actually
     * received against it, so there is nothing to apportion — money is money. Three event kinds:
     * <ol>
     *   <li><b>settlement at the counter</b>, {@code st.amount_paid + st.prepaid_applied}, dated
     *       {@code st.created_at}. {@code prepaid_applied} is cash the store physically received
     *       earlier as an overpayment that went to {@code customers.debt_prepaid}, which no
     *       allocation ever touches, so nothing double counts. A pure cash sale (100 % here) and a
     *       pure credit sale (0 here) are corollaries of the same row, not branches;</li>
     *   <li><b>each debt payment allocation</b> against a {@code SALE} debt,
     *       {@code +a.principal_paid}, dated {@code p.paid_on} and negated when
     *       {@code p.is_reversal} — the stored allocations are replayed on reversal (§5.5), so a
     *       payment and its reversal cancel to exactly {@code 0.00};</li>
     *   <li><b>each return</b>, {@code -cashRefund(r)}, dated {@code r.returned_at}, where
     *       {@code cashRefund(r) = r.refund_amount - debtReduced(r)} and {@code debtReduced(r)} is
     *       the {@code |principal_delta|} of the {@code RETURN_CREDIT} ledger row of that return
     *       (DEBT-08), <b>0 when there is no such row</b>. {@code DebtReturnServiceImpl} writes
     *       that row only for {@code min(refund, principal_remaining) > 0} and refunds the
     *       remainder in cash, so the two always sum to the refund: a refund credited against
     *       outstanding debt is no cash movement and must not reduce realized revenue.</li>
     * </ol>
     *
     * <p>Only the <b>cost</b> needs apportioning: each event contributes
     * {@code amount × costRatio(event date)} with
     * {@code costRatio(t) = netCogs(t) / netRevenue(t)} for that sale, <b>0 when
     * {@code netRevenue(t) = 0}</b> ({@code NULLIF} makes the quotient NULL and the outer
     * {@code COALESCE} makes it zero). Valuing the ratio at each event's <em>own</em> date is what
     * makes the realized margin percentage equal the accrued one structurally (FIN-04) instead of
     * by enforcement, and it is what keeps a closed period reproducible: a payment's ratio counts
     * only the returns that existed on the day of that payment
     * ({@code r.returned_at < p.paid_on + INTERVAL 1 DAY} — {@code paid_on} is a DATE), and a
     * return's own ratio counts the returns up to and including itself.
     *
     * <p>The three properties that survived every review round are kept: the amount multiplies the
     * cost <em>before</em> the single division, so MySQL's DECIMAL division truncation can never
     * bite; every contribution is rounded to 2 dp on its own row before being summed (§6.4); and
     * the window bounds come from the injected {@code Clock} — {@code [start, end)} on the two
     * {@code TIMESTAMP} columns and an inclusive {@code [from, to]} on the {@code DATE}
     * {@code paid_on}, never {@code CURDATE()} or {@code NOW()}.
     *
     * <p>Opening balances are deliberately absent: they have no revenue and no cost behind them
     * and belong to {@link #sumRecoveredOpeningBalance} alone (TRD §6.7 item 1).
     *
     * <p>§6.6 invariant 4 ({@code realizedRevenue <= net revenue}) now holds structurally: an
     * overpayment never becomes an allocation (it goes to {@code customers.debt_prepaid}) and a
     * cash refund subtracts.
     */
    @Query(value = """
            SELECT COALESCE(SUM(ROUND(e.amount, 2)), 0) AS realizedRevenue,
                   COALESCE(SUM(COALESCE(ROUND(e.amount * e.netCogs / NULLIF(e.netRevenue, 0), 2), 0)), 0) AS realizedCogs
            FROM (
                SELECT st.amount_paid + st.prepaid_applied AS amount,
                       (SELECT COALESCE(SUM(li.subtotal), 0)
                          FROM sale_line_items li
                         WHERE li.sale_id = st.id) AS netRevenue,
                       (SELECT COALESCE(SUM(ROUND(li.cost_price_base, 2)), 0)
                          FROM sale_line_items li
                         WHERE li.sale_id = st.id) AS netCogs
                FROM sale_transactions st
                WHERE st.created_at >= :start AND st.created_at < :end
                  AND st.amount_paid + st.prepaid_applied <> 0

                UNION ALL

                SELECT CASE WHEN p.is_reversal THEN -a.principal_paid
                            ELSE a.principal_paid END AS amount,
                       (SELECT COALESCE(SUM(li.subtotal), 0)
                          FROM sale_line_items li
                         WHERE li.sale_id = d.origin_sale_id)
                       - (SELECT COALESCE(SUM(r.refund_amount), 0)
                            FROM sale_returns r
                           WHERE r.original_sale_id = d.origin_sale_id
                             AND r.returned_at < p.paid_on + INTERVAL 1 DAY) AS netRevenue,
                       (SELECT COALESCE(SUM(ROUND(li.cost_price_base, 2)), 0)
                          FROM sale_line_items li
                         WHERE li.sale_id = d.origin_sale_id)
                       - (SELECT COALESCE(SUM(ROUND(rli.cost_price_base * r.base_qty_restored
                                                    / NULLIF(rli.base_qty_deducted, 0), 2)), 0)
                            FROM sale_returns r
                            JOIN sale_line_items rli ON rli.id = r.line_item_id
                           WHERE r.original_sale_id = d.origin_sale_id
                             AND r.returned_at < p.paid_on + INTERVAL 1 DAY) AS netCogs
                FROM debt_payment_allocations a
                JOIN debt_payments p  ON p.id = a.payment_id
                JOIN customer_debts d ON d.id = a.debt_id
                WHERE d.origin_type = 'SALE'
                  AND d.origin_sale_id IS NOT NULL
                  AND a.principal_paid <> 0
                  AND p.paid_on >= :from AND p.paid_on <= :to

                UNION ALL

                SELECT -(r.refund_amount
                         - (SELECT COALESCE(SUM(ABS(l.principal_delta)), 0)
                              FROM customer_debt_ledger l
                             WHERE l.entry_type = 'RETURN_CREDIT'
                               AND l.ref_type = 'RETURN'
                               AND l.ref_id = r.id)) AS amount,
                       (SELECT COALESCE(SUM(li.subtotal), 0)
                          FROM sale_line_items li
                         WHERE li.sale_id = r.original_sale_id)
                       - (SELECT COALESCE(SUM(r2.refund_amount), 0)
                            FROM sale_returns r2
                           WHERE r2.original_sale_id = r.original_sale_id
                             AND r2.returned_at <= r.returned_at) AS netRevenue,
                       (SELECT COALESCE(SUM(ROUND(li.cost_price_base, 2)), 0)
                          FROM sale_line_items li
                         WHERE li.sale_id = r.original_sale_id)
                       - (SELECT COALESCE(SUM(ROUND(r2li.cost_price_base * r2.base_qty_restored
                                                    / NULLIF(r2li.base_qty_deducted, 0), 2)), 0)
                            FROM sale_returns r2
                            JOIN sale_line_items r2li ON r2li.id = r2.line_item_id
                           WHERE r2.original_sale_id = r.original_sale_id
                             AND r2.returned_at <= r.returned_at) AS netCogs
                FROM sale_returns r
                WHERE r.returned_at >= :start AND r.returned_at < :end
            ) e
            """, nativeQuery = true)
    RealizedSalesView sumRealizedCashEvents(@Param("from") LocalDate from,
                                            @Param("to") LocalDate to,
                                            @Param("start") LocalDateTime start,
                                            @Param("end") LocalDateTime end);

    /**
     * D-F5c: principal recovered on {@code OPENING_BALANCE} debts. Its own line and nothing else —
     * there is no revenue and no cost behind an opening balance, so it must never reach
     * {@code realizedSalesProfit} (TRD §6.7 item 1).
     */
    @Query(value = """
            SELECT COALESCE(SUM(CASE WHEN p.is_reversal THEN -a.principal_paid
                                     ELSE a.principal_paid END), 0)
            FROM debt_payment_allocations a
            JOIN debt_payments p  ON p.id = a.payment_id
            JOIN customer_debts d ON d.id = a.debt_id
            WHERE d.origin_type = 'OPENING_BALANCE'
              AND p.paid_on >= :from AND p.paid_on <= :to
            """, nativeQuery = true)
    BigDecimal sumRecoveredOpeningBalance(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
