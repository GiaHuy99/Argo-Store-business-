package com.agrostore.inventory.domain;

import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.PriceType;
import com.agrostore.inventory.persistence.SaleMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.agrostore.inventory.domain.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

class QuantityPolicyTest {

    private final StockSnapshot whole = product(SaleMode.WHOLE_UNIT, BaseUnit.GRAM, "500000", bao50(10));
    private final StockSnapshot partial = fertilizer("500000", 10);

    private static String code(java.util.Optional<QuantityIssue> i) {
        return i.map(QuantityIssue::code).orElse(null);
    }

    @Test
    @DisplayName("AC 1: whole-unit product rejects 1.5 bags")
    void wholeUnitRejectsFraction() {
        assertThat(code(QuantityPolicy.check(whole, bao50(10), bd("1.5")))).isEqualTo("NOT_WHOLE_NUMBER");
        assertThat(QuantityPolicy.check(whole, bao50(10), bd("2"))).isEmpty();
    }

    @Test
    @DisplayName("AC 3/4: partial product — 2.5 ok, 0.05 below min, 2.55 off step")
    void partialMinAndStep() {
        assertThat(QuantityPolicy.check(partial, kg(), bd("2.5"))).isEmpty();
        assertThat(code(QuantityPolicy.check(partial, kg(), bd("0.05")))).isEqualTo("BELOW_MIN");
        assertThat(code(QuantityPolicy.check(partial, kg(), bd("2.55")))).isEqualTo("OFF_STEP");
    }

    @Test
    @DisplayName("At most 3 decimals")
    void decimals() {
        assertThat(code(QuantityPolicy.check(partial, kg(), bd("1.0001")))).isEqualTo("TOO_MANY_DECIMALS");
    }

    @Test
    @DisplayName("AC 7 / 42: PIECE products are whole numbers only and cannot be PARTIAL")
    void pieceProducts() {
        UnitSnapshot packet = new UnitSnapshot(5L, "Gói 10 hạt", bd("10"), true, 5, bd("22000"), bd("25000"), null, null);
        StockSnapshot seeds = product(SaleMode.WHOLE_UNIT, BaseUnit.PIECE, "100", packet);
        assertThat(code(QuantityPolicy.check(seeds, packet, bd("1.5")))).isEqualTo("NOT_WHOLE_NUMBER");
        StockSnapshot illegal = product(SaleMode.PARTIAL, BaseUnit.PIECE, "100", packet);
        assertThat(code(QuantityPolicy.check(illegal, packet, bd("1")))).isEqualTo("PIECE_NOT_PARTIAL");
    }

    @Test
    @DisplayName("AC 6: returns follow the line — 0.5 ok, 0.25 off step; WHOLE lines integers only")
    void returns() {
        assertThat(QuantityPolicy.checkReturn(SaleMode.PARTIAL, PriceType.PARTIAL, kg(), bd("0.5"))).isEmpty();
        assertThat(code(QuantityPolicy.checkReturn(SaleMode.PARTIAL, PriceType.PARTIAL, kg(), bd("0.25"))))
                .isEqualTo("OFF_STEP");
        assertThat(code(QuantityPolicy.checkReturn(SaleMode.PARTIAL, PriceType.WHOLE, bao50(0), bd("0.5"))))
                .isEqualTo("NOT_WHOLE_NUMBER");
    }
}
