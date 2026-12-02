package com.agrostore.reports.repository;

import java.math.BigDecimal;

/**
 * The goods side of the accrued column (TRD §6.2), aggregated in SQL and never through an
 * entity (D-F2). {@code grossCogs} is the per-line {@code ROUND(qty × frozen cost, 2)} summed
 * (D-F3) — it comes from {@code sale_line_items.cost_price_base}, the snapshot taken at the
 * second of sale, so a closed period is reproducible (FIN-01).
 */
public interface AccruedSalesView {

    BigDecimal getGrossRevenue();

    BigDecimal getGrossCogs();
}
