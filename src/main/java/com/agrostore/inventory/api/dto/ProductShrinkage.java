package com.agrostore.inventory.api.dto;

import java.math.BigDecimal;

public record ProductShrinkage(Long productId, String productName, BigDecimal shrinkageBaseQty, String baseUnit) {}
