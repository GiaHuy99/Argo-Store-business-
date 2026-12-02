package com.agrostore.inventory.domain;

import com.agrostore.inventory.persistence.BaseUnit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** "2 × Bao 50kg + 30 Kg loose" (BR-18c, D13). */
public final class StockBreakdownFormatter {

    private StockBreakdownFormatter() {
    }

    public static StockBreakdown breakdown(StockSnapshot s) {
        List<PackMove> sealed = s.units().stream()
                .filter(UnitSnapshot::isPackage)
                .filter(u -> u.sealedCount() > 0)
                .sorted(Comparator.comparing(UnitSnapshot::factor).reversed()
                        .thenComparing(UnitSnapshot::unitId))
                .map(u -> new PackMove(u.unitId(), u.unitName(), u.sealedCount()))
                .toList();
        BigDecimal looseBase = s.looseQty();
        LooseUnit lu = looseUnit(s);
        BigDecimal looseQty = toLooseUnit(looseBase, lu);

        String display;
        if (s.stockBaseQty().signum() == 0) {
            display = "Out of stock";
        } else {
            List<String> parts = new ArrayList<>();
            sealed.forEach(p -> parts.add(p.count() + " × " + p.unitName()));
            if (looseBase.signum() > 0) {
                parts.add(qty(looseQty) + " " + lu.name() + " loose");
            }
            display = String.join(" + ", parts);
        }
        return new StockBreakdown(sealed, looseQty, lu.name(), looseBase, display);
    }

    /** Expresses a base quantity in the product's loose unit, e.g. 25000 g → "25 Kg". */
    public static String looseText(StockSnapshot s, BigDecimal baseQty) {
        LooseUnit lu = looseUnit(s);
        return qty(toLooseUnit(baseQty, lu)) + " " + lu.name();
    }

    /** Up to 3 decimals, trailing zeros trimmed, no thousands separator. */
    public static String qty(BigDecimal v) {
        BigDecimal r = v.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
        return r.signum() == 0 ? "0" : r.toPlainString();
    }

    private record LooseUnit(String name, BigDecimal factor) {
    }

    private static LooseUnit looseUnit(StockSnapshot s) {
        Optional<UnitSnapshot> measure = s.units().stream()
                .filter(u -> !u.isPackage())
                .min(Comparator.comparing(UnitSnapshot::factor).thenComparing(UnitSnapshot::unitId));
        return measure.map(u -> new LooseUnit(u.unitName(), u.factor()))
                .orElseGet(() -> new LooseUnit(baseLabel(s.baseUnit()), BigDecimal.ONE));
    }

    private static BigDecimal toLooseUnit(BigDecimal base, LooseUnit lu) {
        return base.divide(lu.factor(), 3, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private static String baseLabel(BaseUnit b) {
        return switch (b) {
            case GRAM -> "g";
            case MILLILITER -> "ml";
            case PIECE -> "pcs";
        };
    }
}
