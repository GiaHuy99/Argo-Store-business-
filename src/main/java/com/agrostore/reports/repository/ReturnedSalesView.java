package com.agrostore.reports.repository;

import java.math.BigDecimal;

/**
 * The return side, attributed to {@code sale_returns.returned_at} (TRD §6.2). The reversed cost
 * uses the <em>original line's</em> frozen {@code cost_price_base}, so a receipt at a different
 * price between the sale and the return cannot move it (invariant 3).
 */
public interface ReturnedSalesView {

    BigDecimal getRefunds();

    BigDecimal getCogsReversed();
}
