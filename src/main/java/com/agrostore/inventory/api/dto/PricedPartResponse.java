package com.agrostore.inventory.api.dto;

import java.math.BigDecimal;

public record PricedPartResponse(String priceType, BigDecimal qty, BigDecimal unitPrice, BigDecimal subtotal) {}
