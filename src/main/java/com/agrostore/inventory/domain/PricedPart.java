package com.agrostore.inventory.domain;

import com.agrostore.inventory.persistence.PriceType;

import java.math.BigDecimal;

public record PricedPart(PriceType priceType, BigDecimal qty, BigDecimal unitPrice, BigDecimal subtotal) {
}
