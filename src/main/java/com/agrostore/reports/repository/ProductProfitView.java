package com.agrostore.reports.repository;

import java.math.BigDecimal;

/** Per-product accrued figures for a period (TRD §6.3 {@code ProductProfitRow}); margin is derived in Java. */
public interface ProductProfitView {
    Long getProductId();
    String getProductName();
    String getCategory();
    BigDecimal getBaseQtySold();
    BigDecimal getRevenue();
    BigDecimal getCogs();
    BigDecimal getReturnedQty();
    BigDecimal getRefundAmount();
}
