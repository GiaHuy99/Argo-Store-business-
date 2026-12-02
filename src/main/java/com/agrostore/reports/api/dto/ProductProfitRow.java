package com.agrostore.reports.api.dto;

import java.math.BigDecimal;

/**
 * One row of {@code GET /by-product} (TRD §6.3, FIN-08). The field list is the contract.
 *
 * <p><b>Trading margin only.</b> There is deliberately no interest field: interest income has no
 * product behind it, so it cannot be attributed to one (FIN-08). These figures are also
 * <em>accrued</em>, never cash-realized — the realized ratio of D-F5 is per sale, not per line,
 * so it cannot be split across the products of a sale. The screen header must say both
 * ({@link #accrualBasisNote()} carries the sentence for the frontend).
 *
 * <p>{@code revenue} and {@code cogs} may be negative when a period contains returns of sales
 * made earlier: such a row is reported, never dropped, because {@code Σ margin} must equal
 * {@code accrued.salesProfit} (§6.6 invariant 2). Products sold at a loss are never hidden
 * either.
 *
 * @param baseQtySold   quantity in base units (gram / millilitre / piece), 4 dp
 * @param marginPercent {@code null} when {@code revenue} is 0 — never {@code 0} (§6.4)
 */
public record ProductProfitRow(
        Long productId,
        String productName,
        String category,
        BigDecimal baseQtySold,
        BigDecimal revenue,
        BigDecimal cogs,
        BigDecimal margin,
        BigDecimal marginPercent,
        BigDecimal returnedQty,
        BigDecimal refundAmount) {

    /** The sentence FIN-08 requires in the header of the by-product screen. */
    public static String accrualBasisNote() {
        return "Lãi gộp hàng hoá theo dồn tích — không gồm lãi nợ và không phải số thực thu";
    }
}
