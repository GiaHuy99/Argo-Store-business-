package com.agrostore.reports.repository;

import com.agrostore.inventory.persistence.SaleTransaction;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * The reporting dimensions of FIN-08 (slice B3): by product, by category, by customer — and the
 * crop rows the by-season period is derived from.
 *
 * <p>Every figure here is <b>accrued</b>. The realized column is never dimensioned: its ratio is
 * per sale (D-F5), so it cannot be split across the products of a sale without inventing an
 * attribution rule that would then not reconcile with anything.
 *
 * <p>The by-product and by-category queries share one shape, and that shape is what makes §6.6
 * invariant 2 hold exactly: a {@code UNION ALL} of the sales legs (positive, dated by
 * {@code sale_transactions.created_at}) and the return legs (negative, dated by
 * {@code sale_returns.returned_at}), with the <b>identical</b> cost expression and the identical
 * half-open {@code [:start, :end)} window that {@code ProfitSummaryRepository} uses. Because the
 * per-row rounding happens before any summation, regrouping the same rows by product cannot drift
 * from the store-wide total by a cent.
 *
 * <p><b>{@code sale_line_items.cost_price_base} is the line's total frozen cost, not a per-unit
 * cost</b>, despite its name: {@code SaleServiceImpl} writes
 * {@code baseQtyDeducted × avgCostPriceBase} into it (and {@code SaleTransaction.totalCost} is the
 * sum of those line values). So the sale leg's COGS is {@code ROUND(li.cost_price_base, 2)} and a
 * return reverses the returned <i>share</i> of it,
 * {@code ROUND(li.cost_price_base * r.base_qty_restored / li.base_qty_deducted, 2)} — multiply
 * before dividing, because MySQL truncates a {@code DECIMAL/DECIMAL} division. TRD §6.2 writes the
 * formula as {@code base_qty_deducted * cost_price_base}, which double-counts the quantity; the
 * source is authoritative and the doc needs the fix (see the handoff).
 *
 * <p>A return booked in a period whose sale happened earlier therefore produces a row with
 * negative revenue and negative COGS. It is reported, not filtered: dropping it would break
 * invariant 2. Products sold at a loss are never hidden either (FIN-08).
 *
 * <p>{@code category} filters are passed as {@code ""} for "no filter" rather than {@code null},
 * the convention {@code CustomerController} already uses for its {@code search} parameter.
 */
public interface ProfitDimensionRepository extends Repository<SaleTransaction, Long> {

    /**
     * Per-product accrued revenue, COGS, quantity sold and returns for the period. Unpaged on
     * purpose: sorting by a derived {@code margin} and paging it belong in the service, where the
     * sort whitelist lives, and the row count is bounded by the products that actually moved in
     * at most {@code max-range-days} days.
     *
     * @param category {@code products.category} to restrict to, or {@code ""} for all
     */
    @Query(value = """
            SELECT t.productId                       AS productId,
                   p.name                            AS productName,
                   p.category                        AS category,
                   COALESCE(SUM(t.baseQtySold), 0)   AS baseQtySold,
                   COALESCE(SUM(t.revenue), 0)       AS revenue,
                   COALESCE(SUM(t.cogs), 0)          AS cogs,
                   COALESCE(SUM(t.returnedQty), 0)   AS returnedQty,
                   COALESCE(SUM(t.refundAmount), 0)  AS refundAmount
            FROM (
                SELECT li.product_id                                            AS productId,
                       li.base_qty_deducted                                     AS baseQtySold,
                       li.subtotal                                              AS revenue,
                       ROUND(li.cost_price_base, 2)                             AS cogs,
                       CAST(0 AS DECIMAL(16,4))                                 AS returnedQty,
                       CAST(0 AS DECIMAL(14,2))                                 AS refundAmount
                FROM sale_line_items li
                JOIN sale_transactions st ON st.id = li.sale_id
                WHERE st.created_at >= :start AND st.created_at < :end
                UNION ALL
                SELECT li.product_id,
                       CAST(0 AS DECIMAL(16,4)),
                       -r.refund_amount,
                       -ROUND(li.cost_price_base * r.base_qty_restored
                              / NULLIF(li.base_qty_deducted, 0), 2),
                       r.base_qty_restored,
                       r.refund_amount
                FROM sale_returns r
                JOIN sale_line_items li ON li.id = r.line_item_id
                WHERE r.returned_at >= :start AND r.returned_at < :end
            ) t
            JOIN products p ON p.id = t.productId
            WHERE :category = '' OR p.category = :category
            GROUP BY t.productId, p.name, p.category
            """, nativeQuery = true)
    List<ProductProfitView> byProduct(@Param("start") LocalDateTime start,
                                      @Param("end") LocalDateTime end,
                                      @Param("category") String category);

    /** The same rows as {@link #byProduct}, grouped one level up. Flat list, no paging (§6.3). */
    @Query(value = """
            SELECT p.category                          AS category,
                   COUNT(DISTINCT t.productId)         AS productCount,
                   COALESCE(SUM(t.baseQtySold), 0)     AS baseQtySold,
                   COALESCE(SUM(t.revenue), 0)         AS revenue,
                   COALESCE(SUM(t.cogs), 0)            AS cogs,
                   COALESCE(SUM(t.returnedQty), 0)     AS returnedQty,
                   COALESCE(SUM(t.refundAmount), 0)    AS refundAmount
            FROM (
                SELECT li.product_id                                            AS productId,
                       li.base_qty_deducted                                     AS baseQtySold,
                       li.subtotal                                              AS revenue,
                       ROUND(li.cost_price_base, 2)                             AS cogs,
                       CAST(0 AS DECIMAL(16,4))                                 AS returnedQty,
                       CAST(0 AS DECIMAL(14,2))                                 AS refundAmount
                FROM sale_line_items li
                JOIN sale_transactions st ON st.id = li.sale_id
                WHERE st.created_at >= :start AND st.created_at < :end
                UNION ALL
                SELECT li.product_id,
                       CAST(0 AS DECIMAL(16,4)),
                       -r.refund_amount,
                       -ROUND(li.cost_price_base * r.base_qty_restored
                              / NULLIF(li.base_qty_deducted, 0), 2),
                       r.base_qty_restored,
                       r.refund_amount
                FROM sale_returns r
                JOIN sale_line_items li ON li.id = r.line_item_id
                WHERE r.returned_at >= :start AND r.returned_at < :end
            ) t
            JOIN products p ON p.id = t.productId
            GROUP BY p.category
            """, nativeQuery = true)
    List<CategoryProfitView> byCategory(@Param("start") LocalDateTime start,
                                        @Param("end") LocalDateTime end);

    /**
     * Per-customer figures for every customer who moved in the period: a sale, a return of one of
     * their sales, or an interest payment. Customers with no movement are left out — their
     * outstanding balance alone is the debt module's report, not this one.
     *
     * <p>Walk-in sales ({@code sale_transactions.customer_id IS NULL}) cannot be attributed to a
     * customer and are therefore absent here. {@code Σ revenue} over this dimension is the
     * credit-and-named-customer part of {@code accrued.netRevenue}, not the whole of it — only
     * the by-product dimension reconciles with the summary (invariant 2).
     *
     * <p>{@code interestPaid} is read from {@code debt_payments} with reversals subtracting, the
     * identical basis as {@code interest.collected} (§6.2), so a customer's interest can never
     * disagree with the store total.
     */
    @Query(value = """
            SELECT c.id                                                     AS customerId,
                   c.full_name                                              AS fullName,
                   COALESCE(s.revenue, 0) - COALESCE(rt.refunds, 0)         AS revenue,
                   COALESCE(s.cogs, 0) - COALESCE(rt.cogsReversed, 0)       AS cogs,
                   COALESCE(ip.interestPaid, 0)                             AS interestPaid,
                   c.debt_principal                                         AS outstandingPrincipal,
                   c.debt_interest                                          AS outstandingInterest,
                   c.overdue_since                                          AS overdueSince
            FROM customers c
            LEFT JOIN (SELECT st.customer_id AS cid,
                              SUM(li.subtotal) AS revenue,
                              SUM(ROUND(li.cost_price_base, 2)) AS cogs
                         FROM sale_line_items li
                         JOIN sale_transactions st ON st.id = li.sale_id
                        WHERE st.customer_id IS NOT NULL
                          AND st.created_at >= :start AND st.created_at < :end
                        GROUP BY st.customer_id) s ON s.cid = c.id
            LEFT JOIN (SELECT st.customer_id AS cid,
                              SUM(r.refund_amount) AS refunds,
                              SUM(ROUND(li.cost_price_base * r.base_qty_restored
                                        / NULLIF(li.base_qty_deducted, 0), 2)) AS cogsReversed
                         FROM sale_returns r
                         JOIN sale_line_items li ON li.id = r.line_item_id
                         JOIN sale_transactions st ON st.id = r.original_sale_id
                        WHERE st.customer_id IS NOT NULL
                          AND r.returned_at >= :start AND r.returned_at < :end
                        GROUP BY st.customer_id) rt ON rt.cid = c.id
            LEFT JOIN (SELECT p.customer_id AS cid,
                              SUM(CASE WHEN p.is_reversal THEN -p.interest_paid
                                       ELSE p.interest_paid END) AS interestPaid
                         FROM debt_payments p
                        WHERE p.paid_on >= :from AND p.paid_on <= :to
                        GROUP BY p.customer_id) ip ON ip.cid = c.id
            WHERE (:customerId = 0 AND (s.cid IS NOT NULL OR rt.cid IS NOT NULL OR ip.cid IS NOT NULL))
               OR c.id = :customerId
            """, nativeQuery = true)
    List<CustomerProfitView> byCustomer(@Param("start") LocalDateTime start,
                                        @Param("end") LocalDateTime end,
                                        @Param("from") LocalDate from,
                                        @Param("to") LocalDate to,
                                        @Param("customerId") long customerId);

    /** The crop rows the by-season span is derived from (owner decision 4). */
    @Query(value = """
            SELECT cc.crop_type              AS cropType,
                   cc.planting_month         AS plantingMonth,
                   cc.expected_harvest_month AS expectedHarvestMonth
            FROM customer_crops cc
            WHERE cc.customer_id = :customerId
            ORDER BY cc.planting_month, cc.id
            """, nativeQuery = true)
    List<CustomerCropView> cropsOf(@Param("customerId") long customerId);

    /** {@code full_name}, or no row at all when the id does not exist. */
    @Query(value = "SELECT c.full_name FROM customers c WHERE c.id = :customerId", nativeQuery = true)
    List<String> customerName(@Param("customerId") long customerId);
}
