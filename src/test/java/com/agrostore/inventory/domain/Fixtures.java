package com.agrostore.inventory.domain;

import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;

import java.math.BigDecimal;
import java.util.List;

/** Test data builders for the pure domain. Ids: Bao 50kg = 1, Kg = 2, Bao 25kg = 3, Bao 5kg = 4. */
final class Fixtures {

    static final long BAO50 = 1L, KG = 2L, BAO25 = 3L, BAO5 = 4L;

    private Fixtures() {
    }

    static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    static UnitSnapshot bao50(int sealed) {
        return new UnitSnapshot(BAO50, "Bao 50kg", bd("50000"), true, sealed,
                bd("900000"), bd("1000000"), bd("0.1"), bd("0.1"));
    }

    static UnitSnapshot kg() {
        return new UnitSnapshot(KG, "Kg", bd("1000"), false, 0, null, bd("20000"), bd("0.1"), bd("0.1"));
    }

    static UnitSnapshot bao25(int sealed) {
        return new UnitSnapshot(BAO25, "Bao 25kg", bd("25000"), true, sealed,
                bd("480000"), bd("500000"), bd("0.1"), bd("0.1"));
    }

    static UnitSnapshot bao5(int sealed) {
        return new UnitSnapshot(BAO5, "Bao 5kg", bd("5000"), true, sealed,
                bd("100000"), bd("105000"), bd("0.1"), bd("0.1"));
    }

    static StockSnapshot fertilizer(String stockGrams, int sealed50) {
        return new StockSnapshot(10L, "Fertilizer", BaseUnit.GRAM, SaleMode.PARTIAL, bd(stockGrams),
                List.of(bao50(sealed50), kg()));
    }

    static StockSnapshot product(SaleMode mode, BaseUnit base, String stock, UnitSnapshot... units) {
        return new StockSnapshot(20L, "Product", base, mode, bd(stock), List.of(units));
    }
}
