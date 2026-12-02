package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.ReceiptTotals;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.api.dto.StockReceiptRequest;
import com.agrostore.inventory.api.dto.StockReceiptResponse;
import com.agrostore.inventory.it.InventoryIntegrationTestBase;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.SaleMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** INV-04 as amended by INV-06 (BR-19…BR-25): full quantity sellable, shrinkage recorded separately. */
class StockReceiptServiceImplTest extends InventoryIntegrationTestBase {

    private StockReceiptResponse receipt(Long p, Long unit, String qty, String price) {
        return receiptService.create(new StockReceiptRequest(p, unit, bd(qty), bd(price), null));
    }

    private java.math.BigDecimal wac(Long p) {
        return productRepository.findById(p).map(Product::getAvgCostPriceBase).orElseThrow();
    }

    @Test
    @DisplayName("AC 25 + 27: 10 bags @ 900 000 → 500 000 g sellable, shrinkage 10 000 g / 180 000, WAC 18")
    void fullQuantitySellable() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "1000000", null);

        StockReceiptResponse r = receipt(p, bao, "10", "900000");

        assertThat(r.receivedBaseQty()).isEqualByComparingTo("500000");
        assertThat(r.shrinkageRate()).isEqualByComparingTo("0.02");
        assertThat(r.shrinkageBaseQty()).isEqualByComparingTo("10000");
        assertThat(r.shrinkageCost()).isEqualByComparingTo("180000.00");
        assertThat(r.sealedAdded()).isEqualTo(10);
        assertThat(stock(p)).isEqualByComparingTo("500000");
        assertThat(sealed(bao)).isEqualTo(10);
        assertThat(wac(p)).isEqualByComparingTo("18");
        assertThat(display(p)).isEqualTo("10 × Bao 50kg");
    }

    @Test
    @DisplayName("AC 26: all 10 received bags can be sold whole")
    void sellAllReceived() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "1000000", null);
        receipt(p, bao, "10", "900000");

        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "10")));

        assertThat(s.totalAmount()).isEqualByComparingTo("10000000.00");
        assertThat(stock(p)).isEqualByComparingTo("0");
        assertThat(display(p)).isEqualTo("Out of stock");
    }

    @Test
    @DisplayName("AC 28: WAC (100 000×18 + 500 000×20) / 600 000 = 19.6667")
    void weightedAverage() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "1000000", null);
        receipt(p, bao, "2", "900000");
        receipt(p, bao, "10", "1000000");
        assertThat(wac(p)).isEqualByComparingTo("19.6667");
        assertThat(stock(p)).isEqualByComparingTo("600000");
    }

    @Test
    @DisplayName("AC 18: package units arrive sealed; measure units and fractions go to loose")
    void sealedVsLoose() {
        List<Long> f = fertilizer(0);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);
        receipt(p, bao, "2.5", "900000");
        receipt(p, kg, "20", "18000");
        assertThat(sealed(bao)).isEqualTo(2);
        assertThat(stock(p)).isEqualByComparingTo("145000");
        assertThat(display(p)).isEqualTo("2 × Bao 50kg + 45 Kg loose");
    }

    @Test
    @DisplayName("AC 41: shrinkage cost rounded HALF_UP to 2 dp — 3 × Chai 500ml @ 99 999.99 → 6 000.00")
    void shrinkageRounding() {
        Long p = product(BaseUnit.MILLILITER, SaleMode.WHOLE_UNIT);
        Long chai = packageUnit(p, "Chai 500ml", "500", "120000", null);
        StockReceiptResponse r = receipt(p, chai, "3", "99999.99");
        assertThat(r.shrinkageBaseQty()).isEqualByComparingTo("30");
        assertThat(r.shrinkageCost()).isEqualByComparingTo("6000.00");
    }

    @Test
    @DisplayName("AC 30: totals per filter (shrinkage cost and qty per product)")
    void totals() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "1000000", null);
        receipt(p, bao, "10", "900000");
        receipt(p, bao, "5", "900000");

        ReceiptTotals t = receiptService.totals(p, null, null);
        assertThat(t.shrinkageCost()).isEqualByComparingTo("270000.00");
        assertThat(t.byProduct()).singleElement().satisfies(b ->
                assertThat(b.shrinkageBaseQty()).isEqualByComparingTo("15000"));
        assertThat(receiptService.search(p, null, null, org.springframework.data.domain.PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(2);
    }

    @Test
    @DisplayName("AC 29 + 45: idempotent receipt — retry adds stock once")
    void idempotentReceipt() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "1000000", null);
        StockReceiptRequest req = new StockReceiptRequest(p, bao, bd("2"), bd("900000"), null);
        String k = key();
        long receipts = count("stock_receipts");

        IdempotentResult<StockReceiptResponse> a = receiptService.create(req, k);
        IdempotentResult<StockReceiptResponse> b = receiptService.create(req, k);

        assertThat(b.replayed()).isTrue();
        assertThat(b.body().id()).isEqualTo(a.body().id());
        assertThat(count("stock_receipts")).isEqualTo(receipts + 1);
        assertThat(stock(p)).isEqualByComparingTo("100000");
    }
}
