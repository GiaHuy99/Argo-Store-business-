package com.agrostore.inventory.domain;

import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.PriceType;
import com.agrostore.inventory.persistence.SaleMode;

import java.math.BigDecimal;
import java.util.Optional;

/** Quantity rules BR-2, BR-3, BR-4, BR-15. Pure function. */
public final class QuantityPolicy {

    public static final int MAX_DECIMALS = 3;

    private QuantityPolicy() {
    }

    /** Checks a sale quantity for unit {@code u} of product {@code s}. Empty when valid. */
    public static Optional<QuantityIssue> check(StockSnapshot s, UnitSnapshot u, BigDecimal qty) {
        if (s.saleMode() == SaleMode.PARTIAL && s.baseUnit() == BaseUnit.PIECE) {
            return issue("PIECE_NOT_PARTIAL", "Products counted in pieces cannot be sold partially");
        }
        Optional<QuantityIssue> basic = basic(qty);
        if (basic.isPresent()) {
            return basic;
        }
        if (s.effectiveSaleMode() == SaleMode.WHOLE_UNIT) {
            return isWhole(qty) ? Optional.empty()
                    : issue("NOT_WHOLE_NUMBER", "This product is sold in whole " + u.unitName() + " only");
        }
        BigDecimal step = u.qtyStep();
        BigDecimal min = u.minSaleQty() != null ? u.minSaleQty() : step;
        if (min != null && qty.compareTo(min) < 0) {
            return issue("BELOW_MIN", "Minimum quantity for " + u.unitName() + " is " + plain(min));
        }
        if (step != null && step.signum() > 0) {
            BigDecimal base = min != null ? min : BigDecimal.ZERO;
            if (qty.subtract(base).remainder(step).signum() != 0) {
                return issue("OFF_STEP", "Quantity for " + u.unitName() + " must go up in steps of "
                        + plain(step) + " from " + plain(base));
            }
        }
        return Optional.empty();
    }

    /**
     * Checks a return quantity against the sale line it returns (BR-11): the line's sale
     * mode and price type apply, not the product's current mode. Min does not apply to returns.
     */
    public static Optional<QuantityIssue> checkReturn(SaleMode lineSaleMode, PriceType linePriceType,
                                                      UnitSnapshot u, BigDecimal qty) {
        Optional<QuantityIssue> basic = basic(qty);
        if (basic.isPresent()) {
            return basic;
        }
        if (lineSaleMode == SaleMode.WHOLE_UNIT || linePriceType == PriceType.WHOLE) {
            return isWhole(qty) ? Optional.empty()
                    : issue("NOT_WHOLE_NUMBER", "Return quantity must be a whole number of " + u.unitName());
        }
        BigDecimal step = u.qtyStep();
        if (step != null && step.signum() > 0 && qty.remainder(step).signum() != 0) {
            return issue("OFF_STEP", "Return quantity must be a multiple of " + plain(step) + " " + u.unitName());
        }
        return Optional.empty();
    }

    public static boolean isWhole(BigDecimal qty) {
        return qty.stripTrailingZeros().scale() <= 0;
    }

    private static Optional<QuantityIssue> basic(BigDecimal qty) {
        if (qty == null || qty.signum() <= 0) {
            return issue("BELOW_MIN", "Quantity must be greater than zero");
        }
        if (qty.stripTrailingZeros().scale() > MAX_DECIMALS) {
            return issue("TOO_MANY_DECIMALS", "Quantity can have at most " + MAX_DECIMALS + " decimals");
        }
        return Optional.empty();
    }

    private static Optional<QuantityIssue> issue(String code, String message) {
        return Optional.of(new QuantityIssue(code, message));
    }

    static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
