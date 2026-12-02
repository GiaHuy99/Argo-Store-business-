package com.agrostore.inventory.domain;

import com.agrostore.inventory.exception.PriceNotConfiguredException;
import com.agrostore.inventory.persistence.PriceType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.agrostore.inventory.domain.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SalePricingCalculatorTest {

    private static BigDecimal total(List<PricedPart> parts) {
        return parts.stream().map(PricedPart::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    @DisplayName("AC 32: 1 bag = 900 000 WHOLE; 10 kg = 200 000 PARTIAL")
    void ownersExample() {
        List<PricedPart> bag = SalePricingCalculator.price(bao50(1), bd("1"));
        assertThat(bag).singleElement().satisfies(p -> {
            assertThat(p.priceType()).isEqualTo(PriceType.WHOLE);
            assertThat(p.subtotal()).isEqualByComparingTo("900000.00");
        });
        List<PricedPart> kg = SalePricingCalculator.price(kg(), bd("10"));
        assertThat(kg).singleElement().satisfies(p -> {
            assertThat(p.priceType()).isEqualTo(PriceType.PARTIAL);
            assertThat(p.subtotal()).isEqualByComparingTo("200000.00");
        });
    }

    @Test
    @DisplayName("AC 33: 0.5 bag = 500 000 PARTIAL")
    void halfBag() {
        assertThat(SalePricingCalculator.price(bao50(2), bd("0.5"))).singleElement().satisfies(p -> {
            assertThat(p.priceType()).isEqualTo(PriceType.PARTIAL);
            assertThat(p.subtotal()).isEqualByComparingTo("500000.00");
        });
    }

    @Test
    @DisplayName("AC 34: 2.5 bags split into WHOLE 2 × 900 000 + PARTIAL 0.5 × 1 000 000 = 2 300 000")
    void mixedSplit() {
        List<PricedPart> parts = SalePricingCalculator.price(bao50(2), bd("2.5"));
        assertThat(parts).extracting(PricedPart::priceType).containsExactly(PriceType.WHOLE, PriceType.PARTIAL);
        assertThat(parts.get(0).qty()).isEqualByComparingTo("2");
        assertThat(parts.get(1).qty()).isEqualByComparingTo("0.5");
        assertThat(total(parts)).isEqualByComparingTo("2300000.00");
    }

    @Test
    @DisplayName("AC 35: whole price applies even when no sealed package is left (pricing ignores stock)")
    void wholePriceWhenLoose() {
        assertThat(SalePricingCalculator.price(bao50(0), bd("1"))).singleElement()
                .satisfies(p -> assertThat(p.subtotal()).isEqualByComparingTo("900000.00"));
    }

    @Test
    @DisplayName("AC 36: each package size uses its own price")
    void independentSizes() {
        assertThat(total(SalePricingCalculator.price(bao25(1), bd("1")))).isEqualByComparingTo("480000.00");
        assertThat(total(SalePricingCalculator.price(bao50(1), bd("1")))).isEqualByComparingTo("900000.00");
    }

    @Test
    @DisplayName("AC 40: HALF_UP to 2 decimals — 0.333 × 22 222.50 = 7 400.09")
    void rounding() {
        UnitSnapshot kg = new UnitSnapshot(2L, "Kg", bd("1000"), false, 0, null, bd("22222.50"), null, null);
        assertThat(SalePricingCalculator.price(kg, bd("0.333"))).singleElement()
                .satisfies(p -> assertThat(p.subtotal()).isEqualByComparingTo("7400.09"));
    }

    @Test
    @DisplayName("Missing price → PRICE_NOT_CONFIGURED")
    void missingPrice() {
        UnitSnapshot noPartial = new UnitSnapshot(1L, "Bao 50kg", bd("50000"), true, 1,
                bd("900000"), null, null, null);
        assertThatThrownBy(() -> SalePricingCalculator.price(noPartial, bd("0.5")))
                .isInstanceOf(PriceNotConfiguredException.class);
    }
}
