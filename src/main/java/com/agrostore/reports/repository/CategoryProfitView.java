package com.agrostore.reports.repository;

import java.math.BigDecimal;

/** Per-category accrued figures for a period; {@code category} is {@code products.category} verbatim. */
public interface CategoryProfitView {
    String getCategory();
    Long getProductCount();
    BigDecimal getBaseQtySold();
    BigDecimal getRevenue();
    BigDecimal getCogs();
    BigDecimal getReturnedQty();
    BigDecimal getRefundAmount();
}
