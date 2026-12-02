package com.agrostore.inventory.domain;

import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.agrostore.inventory.domain.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

class StockBreakdownFormatterTest {

    @Test
    @DisplayName("Sealed sizes largest first, then loose in the smallest measure unit")
    void multipleSizes() {
        StockSnapshot s = product(SaleMode.PARTIAL, BaseUnit.GRAM, "32000", bao5(1), bao25(1), kg());
        StockBreakdown b = StockBreakdownFormatter.breakdown(s);
        assertThat(b.display()).isEqualTo("1 × Bao 25kg + 1 × Bao 5kg + 2 Kg loose");
        assertThat(b.looseQty()).isEqualByComparingTo("2");
        assertThat(b.looseBaseQty()).isEqualByComparingTo("2000");
    }

    @Test
    @DisplayName("AC 25: only whole packages → no loose part")
    void onlySealed() {
        assertThat(StockBreakdownFormatter.breakdown(fertilizer("500000", 10)).display()).isEqualTo("10 × Bao 50kg");
    }

    @Test
    @DisplayName("No measure unit → loose shown in base unit")
    void baseUnitLoose() {
        UnitSnapshot chai = new UnitSnapshot(7L, "Chai 500ml", bd("500"), true, 2, bd("1"), bd("1"), null, null);
        StockSnapshot s = product(SaleMode.WHOLE_UNIT, BaseUnit.MILLILITER, "1250", chai);
        assertThat(StockBreakdownFormatter.breakdown(s).display()).isEqualTo("2 × Chai 500ml + 250 ml loose");
    }

    @Test
    @DisplayName("Zero stock → Out of stock; decimals trimmed")
    void formats() {
        assertThat(StockBreakdownFormatter.breakdown(fertilizer("0", 0)).display()).isEqualTo("Out of stock");
        assertThat(StockBreakdownFormatter.breakdown(fertilizer("47500", 0)).display()).isEqualTo("47.5 Kg loose");
    }
}
