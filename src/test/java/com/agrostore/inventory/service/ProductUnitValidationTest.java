package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.PackagingUnitRequest;
import com.agrostore.inventory.api.dto.ProductRequest;
import com.agrostore.inventory.api.dto.ProductResponse;
import com.agrostore.inventory.exception.InvalidQuantityException;
import com.agrostore.inventory.exception.InventoryBusinessException;
import com.agrostore.inventory.exception.PriceNotConfiguredException;
import com.agrostore.inventory.exception.UnitHasSealedStockException;
import com.agrostore.inventory.it.InventoryIntegrationTestBase;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Product / unit rules (BR-4, BR-14, BR-32, D7) and the seeded demo data (Step 7). */
class ProductUnitValidationTest extends InventoryIntegrationTestBase {

    @Test
    @DisplayName("AC 7 / 42: PIECE product cannot be PARTIAL")
    void pieceNotPartial() {
        assertThatThrownBy(() -> productService.create(new ProductRequest(
                "Seeds", "Seeds", "SEED", BaseUnit.PIECE, SaleMode.PARTIAL, null)))
                .isInstanceOf(InvalidQuantityException.class)
                .satisfies(e -> assertThat(((InventoryBusinessException) e).getCode()).isEqualTo("PIECE_NOT_PARTIAL"));
        Long p = product(BaseUnit.PIECE, SaleMode.WHOLE_UNIT);
        assertThatThrownBy(() -> productService.update(p, new ProductRequest(
                "Seeds", "Seeds", "SEED", BaseUnit.PIECE, SaleMode.PARTIAL, null)))
                .isInstanceOf(InvalidQuantityException.class);
    }

    @Test
    @DisplayName("AC 37: required prices — package needs whole price; measure unit / PARTIAL product needs partial price")
    void requiredPrices() {
        Long p = product(BaseUnit.GRAM, SaleMode.PARTIAL);
        assertThatThrownBy(() -> unitService.create(p, new PackagingUnitRequest(
                "Bao", bd("50000"), true, null, bd("1"), bd("0.1"), bd("0.1"), false)))
                .isInstanceOf(PriceNotConfiguredException.class);
        assertThatThrownBy(() -> unitService.create(p, new PackagingUnitRequest(
                "Bao", bd("50000"), true, bd("1"), null, bd("0.1"), bd("0.1"), false)))
                .isInstanceOf(PriceNotConfiguredException.class);
        assertThatThrownBy(() -> unitService.create(p, new PackagingUnitRequest(
                "Kg", bd("1000"), false, null, null, bd("0.1"), bd("0.1"), false)))
                .isInstanceOf(PriceNotConfiguredException.class);
    }

    @Test
    @DisplayName("D7: a unit holding sealed packages cannot become a measure unit, change size or be removed")
    void sealedStockGuards() {
        List<Long> f = fertilizer(1);
        Long p = f.get(0), bao = f.get(1);
        assertThatThrownBy(() -> unitService.update(p, bao, new PackagingUnitRequest(
                "Bao 50kg", bd("50000"), false, null, bd("1000000"), bd("0.1"), bd("0.1"), false)))
                .isInstanceOf(UnitHasSealedStockException.class);
        assertThatThrownBy(() -> unitService.update(p, bao, new PackagingUnitRequest(
                "Bao 50kg", bd("25000"), true, bd("900000"), bd("1000000"), bd("0.1"), bd("0.1"), false)))
                .isInstanceOf(UnitHasSealedStockException.class);
        assertThatThrownBy(() -> unitService.delete(p, bao)).isInstanceOf(UnitHasSealedStockException.class);
    }

    @Test
    @DisplayName("AC 8 / 10 / Step 7: seeded demo data loads with sale modes and stock breakdowns")
    void seededData() {
        List<ProductResponse> all = productService.search("", PageRequest.of(0, 200)).getContent();
        ProductResponse npk = all.stream().filter(x -> x.name().equals("Phân bón NPK 16-16-8")).findFirst().orElseThrow();
        assertThat(npk.saleMode()).isEqualTo("PARTIAL");
        assertThat(npk.stockBreakdown().display()).isEqualTo("10 × Bao 50kg");
        assertThat(all).filteredOn(x -> x.baseUnit().equals("PIECE")).allMatch(x -> x.saleMode().equals("WHOLE_UNIT"));
        assertThat(all).allMatch(x -> x.stockBreakdown() != null && !x.stockBreakdown().display().isBlank());
    }
}
