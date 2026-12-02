package com.agrostore.reports.api.dto;

import java.math.BigDecimal;

/**
 * One row of {@code GET /by-category} (TRD §6.3: a flat list, no paging — a store has few
 * categories). Same figures as {@link ProductProfitRow} without the product identity, and the
 * same two caveats: trading margin, accrued basis, no interest.
 *
 * <p>{@code category} is {@code products.category} verbatim; the schema has no category table.
 */
public record CategoryProfitRow(
        String category,
        long productCount,
        BigDecimal baseQtySold,
        BigDecimal revenue,
        BigDecimal cogs,
        BigDecimal margin,
        BigDecimal marginPercent,
        BigDecimal returnedQty,
        BigDecimal refundAmount) {
}
