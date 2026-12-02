package com.agrostore.inventory.api.dto;

import java.math.BigDecimal;
import java.util.List;

public record ReceiptTotals(BigDecimal shrinkageCost, List<ProductShrinkage> byProduct) {}
