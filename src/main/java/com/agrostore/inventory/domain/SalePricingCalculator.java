package com.agrostore.inventory.domain;

import com.agrostore.inventory.exception.PriceNotConfiguredException;
import com.agrostore.inventory.persistence.PriceType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Dual pricing (BR-33, BR-34, BR-38, D4, D12). The price depends only on the quantity
 * the customer buys, never on where the stock physically comes from.
 */
public final class SalePricingCalculator {

    public static final int MONEY_SCALE = 2;

    private SalePricingCalculator() {
    }

    /** 1 or 2 parts; WHOLE first. */
    public static List<PricedPart> price(UnitSnapshot u, BigDecimal qty) {
        List<PricedPart> parts = new ArrayList<>(2);
        if (u.isPackage()) {
            BigDecimal whole = qty.setScale(0, RoundingMode.FLOOR);
            BigDecimal frac = qty.subtract(whole);
            if (whole.signum() > 0) {
                parts.add(part(PriceType.WHOLE, whole, require(u.wholePackagePrice(), u, "whole package")));
            }
            if (frac.signum() > 0) {
                parts.add(part(PriceType.PARTIAL, frac.stripTrailingZeros(), require(u.partialPrice(), u, "partial")));
            }
        } else {
            parts.add(part(PriceType.PARTIAL, qty, require(u.partialPrice(), u, "partial")));
        }
        return List.copyOf(parts);
    }

    public static BigDecimal money(BigDecimal v) {
        return v.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    private static PricedPart part(PriceType type, BigDecimal qty, BigDecimal unitPrice) {
        return new PricedPart(type, qty, unitPrice, money(qty.multiply(unitPrice)));
    }

    private static BigDecimal require(BigDecimal price, UnitSnapshot u, String kind) {
        if (price == null) {
            throw new PriceNotConfiguredException(
                    "No " + kind + " price is set for unit '" + u.unitName() + "'");
        }
        return price;
    }
}
