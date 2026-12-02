package com.agrostore.inventory.domain;

import java.math.BigDecimal;
import java.util.List;

public record StockBreakdown(List<PackMove> sealed, BigDecimal looseQty, String looseUnitName,
                             BigDecimal looseBaseQty, String display) {
}
