package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.PreviewEntry;
import com.agrostore.inventory.api.dto.SaleLineItemResponse;
import com.agrostore.inventory.api.dto.SalePreviewResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.exception.IdempotencyKeyReusedException;
import com.agrostore.inventory.exception.InsufficientStockException;
import com.agrostore.inventory.exception.InvalidQuantityException;
import com.agrostore.inventory.exception.InventoryBusinessException;
import com.agrostore.inventory.it.InventoryIntegrationTestBase;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** INV-06 sale confirm + preview against real MySQL (contracts §H: Sale API, Preview, Concurrency, Rollback, Idempotency). */
class SaleServiceImplTest extends InventoryIntegrationTestBase {

    @Test
    @DisplayName("AC 2: whole-unit product, 2 bags → 1 800 000, stock −100 000 g, WHOLE line")
    void wholeUnitSale() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "900000", null);
        receive(p, bao, "3", "760000");

        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "2")));

        assertThat(s.totalAmount()).isEqualByComparingTo("1800000.00");
        assertThat(s.lineItems()).singleElement().satisfies(l -> {
            assertThat(l.priceType()).isEqualTo("WHOLE");
            assertThat(l.saleMode()).isEqualTo("WHOLE_UNIT");
        });
        assertThat(stock(p)).isEqualByComparingTo("50000");
        assertThat(sealed(bao)).isEqualTo(1);
    }

    @Test
    @DisplayName("AC 1: whole-unit product rejects 1.5 bags (400) and stock is unchanged")
    void wholeUnitRejectsFraction() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "900000", null);
        receive(p, bao, "3", "760000");

        assertThatThrownBy(() -> saleService.create(sale(line(p, bao, "1.5"))))
                .isInstanceOf(InvalidQuantityException.class)
                .satisfies(e -> assertThat(((InventoryBusinessException) e).getDetail()).isEqualTo("NOT_WHOLE_NUMBER"));
        assertThat(stock(p)).isEqualByComparingTo("150000");
    }

    @Test
    @DisplayName("AC 3 + 5: partial Kg sale priced by partial price; over-selling → 409")
    void partialSaleAndInsufficient() {
        Long p = product(BaseUnit.GRAM, SaleMode.PARTIAL);
        Long kg = measureUnit(p, "Kg", "1000", "22000", "0.1");
        receive(p, kg, "4", "15000");

        SaleTransactionResponse s = saleService.create(sale(line(p, kg, "2.5")));
        assertThat(s.totalAmount()).isEqualByComparingTo("55000.00");
        assertThat(stock(p)).isEqualByComparingTo("1500");

        assertThatThrownBy(() -> saleService.create(sale(line(p, kg, "1.6"))))
                .isInstanceOf(InsufficientStockException.class);
        assertThat(stock(p)).isEqualByComparingTo("1500");
    }

    @Test
    @DisplayName("AC 11, 12, 24: opened-package priority + pack events on the sale detail")
    void openedPackagePriority() {
        List<Long> f = fertilizer(3);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);

        SaleTransactionResponse s1 = saleService.create(sale(line(p, kg, "5")));
        assertThat(display(p)).isEqualTo("2 × Bao 50kg + 45 Kg loose");
        saleService.create(sale(line(p, kg, "10")));
        assertThat(display(p)).isEqualTo("2 × Bao 50kg + 35 Kg loose");
        saleService.create(sale(line(p, kg, "5")));
        assertThat(display(p)).isEqualTo("2 × Bao 50kg + 30 Kg loose");
        assertThat(sealed(bao)).isEqualTo(2);

        SaleTransactionResponse s4 = saleService.create(sale(line(p, kg, "40")));
        assertThat(display(p)).isEqualTo("1 × Bao 50kg + 40 Kg loose");

        assertThat(saleService.findById(s1.id()).lineItems().get(0).packEvents())
                .singleElement().satisfies(e -> {
                    assertThat(e.eventType()).isEqualTo("OPENED");
                    assertThat(e.count()).isEqualTo(1);
                    assertThat(e.unitName()).isEqualTo("Bao 50kg");
                });
        assertThat(saleService.findById(s4.id()).lineItems().get(0).packEvents())
                .extracting(e -> e.eventType() + ":" + e.count()).containsExactly("OPENED:1");
    }

    @Test
    @DisplayName("AC 13: multiple package sizes — opens the 5 kg bag, not the 25 kg")
    void multipleSizes() {
        Long p = product(BaseUnit.GRAM, SaleMode.PARTIAL);
        Long b25 = packageUnit(p, "Bao 25kg", "25000", "480000", "500000");
        Long b5 = packageUnit(p, "Bao 5kg", "5000", "100000", "105000");
        Long kg = measureUnit(p, "Kg", "1000", "22000", "0.1");
        receive(p, b25, "1", "400000");
        receive(p, b5, "1", "80000");
        receive(p, kg, "2", "16000");
        assertThat(display(p)).isEqualTo("1 × Bao 25kg + 1 × Bao 5kg + 2 Kg loose");

        saleService.create(sale(line(p, kg, "3")));
        assertThat(display(p)).isEqualTo("1 × Bao 25kg + 4 Kg loose");
        assertThat(sealed(b5)).isZero();
        assertThat(sealed(b25)).isEqualTo(1);
    }

    @Test
    @DisplayName("AC 34: 2.5 bags stored as WHOLE + PARTIAL lines of one entry = 2 300 000")
    void mixedEntry() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);
        receive(p, kg, "50", "15000");                 // 2 sealed + 50 kg loose

        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "2.5")));

        assertThat(s.totalAmount()).isEqualByComparingTo("2300000.00");
        List<SaleLineItemResponse> lines = s.lineItems();
        assertThat(lines).extracting(SaleLineItemResponse::priceType).containsExactly("WHOLE", "PARTIAL");
        assertThat(lines).extracting(SaleLineItemResponse::entryIndex).containsOnly(0);
        assertThat(lines.get(0).subtotal()).isEqualByComparingTo("1800000.00");
        assertThat(lines.get(1).subtotal()).isEqualByComparingTo("500000.00");
        assertThat(display(p)).isEqualTo("25 Kg loose");
    }

    @Test
    @DisplayName("AC 35 + 16: whole bag charged at whole price even when served from loose")
    void wholePriceFromLoose() {
        List<Long> f = fertilizer(0);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);
        receive(p, kg, "60", "15000");

        SalePreviewResponse preview = saleService.preview(sale(line(p, bao, "1")));
        assertThat(preview.entries().get(0).fromLooseAtWholePrice()).isTrue();

        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "1")));
        assertThat(s.lineItems()).singleElement().satisfies(l -> {
            assertThat(l.priceType()).isEqualTo("WHOLE");
            assertThat(l.subtotal()).isEqualByComparingTo("900000.00");
        });
        assertThat(display(p)).isEqualTo("10 Kg loose");
    }

    @Test
    @DisplayName("D3: two lines of the same product share one running stock")
    void sameProductTwoLines() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);

        saleService.create(sale(line(p, kg, "10"), line(p, kg, "30")));

        assertThat(sealed(bao)).isEqualTo(1);           // only one bag opened for both lines
        assertThat(display(p)).isEqualTo("1 × Bao 50kg + 10 Kg loose");
    }

    @Test
    @DisplayName("AC 22 + 39: preview writes nothing and its total equals the confirmed total")
    void previewMatchesConfirm() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);
        saleService.create(sale(line(p, kg, "15")));    // 1 bag + 35 kg loose… plus 1 sealed

        long sales = count("sale_transactions");
        SalePreviewResponse pr = saleService.preview(sale(line(p, kg, "10"), line(p, bao, "1.5")));
        assertThat(count("sale_transactions")).isEqualTo(sales);
        assertThat(sealed(bao)).isEqualTo(1);
        assertThat(pr.canConfirm()).isTrue();
        PreviewEntry first = pr.entries().get(0);
        assertThat(first.allocationText()).isEqualTo("Takes 10 Kg from the open bag");

        SaleTransactionResponse s = saleService.create(sale(line(p, kg, "10"), line(p, bao, "1.5")));
        assertThat(s.totalAmount()).isEqualByComparingTo(pr.totalAmount());
        assertThat(display(p)).isEqualTo(pr.stockAfter().get(0).breakdown().display());
    }

    @Test
    @DisplayName("D10: preview reports problems as issues, never 409")
    void previewIssues() {
        List<Long> f = fertilizer(1);
        Long p = f.get(0), kg = f.get(2);
        SalePreviewResponse pr = saleService.preview(sale(line(p, kg, "51"), line(p, kg, "0.05")));
        assertThat(pr.canConfirm()).isFalse();
        assertThat(pr.entries().get(0).issue().code()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(pr.entries().get(1).issue().code()).isEqualTo("INVALID_QUANTITY");
        assertThat(pr.entries().get(1).issue().detail()).isEqualTo("BELOW_MIN");
    }

    @Test
    @DisplayName("AC 44: a failing line rolls back the whole sale")
    void rollback() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);
        long sales = count("sale_transactions"), lines = count("sale_line_items"), events = count("sale_line_pack_events");

        assertThatThrownBy(() -> saleService.create(sale(line(p, kg, "5"), line(p, bao, "1"), line(p, kg, "100"))))
                .isInstanceOf(InsufficientStockException.class);

        assertThat(count("sale_transactions")).isEqualTo(sales);
        assertThat(count("sale_line_items")).isEqualTo(lines);
        assertThat(count("sale_line_pack_events")).isEqualTo(events);
        assertThat(stock(p)).isEqualByComparingTo("100000");
        assertThat(sealed(bao)).isEqualTo(2);
    }

    @Test
    @DisplayName("AC 43: two concurrent sales for the last 30 kg (20 kg each) → one succeeds, one 409")
    void concurrentSales() throws Exception {
        List<Long> f = fertilizer(0);
        Long p = f.get(0), kg = f.get(2);
        receive(p, kg, "30", "15000");

        List<Object> results = runConcurrently(
                () -> saleService.create(sale(line(p, kg, "20")), key()),
                () -> saleService.create(sale(line(p, kg, "20")), key()));

        assertThat(results).filteredOn(r -> r instanceof IdempotentResult<?>).hasSize(1);
        assertThat(results).filteredOn(r -> r instanceof InsufficientStockException).hasSize(1);
        assertThat(stock(p)).isEqualByComparingTo("10000");
    }

    @Test
    @DisplayName("D11: multi-product sales in opposite line order do not deadlock")
    void noDeadlock() throws Exception {
        List<Long> a = fertilizer(4), b = fertilizer(4);
        List<Object> results = runConcurrently(
                () -> saleService.create(sale(line(a.get(0), a.get(2), "1"), line(b.get(0), b.get(2), "1")), key()),
                () -> saleService.create(sale(line(b.get(0), b.get(2), "1"), line(a.get(0), a.get(2), "1")), key()));
        assertThat(results).allMatch(r -> r instanceof IdempotentResult<?>);
        assertThat(stock(a.get(0))).isEqualByComparingTo("198000");
        assertThat(stock(b.get(0))).isEqualByComparingTo("198000");
    }

    @Test
    @DisplayName("AC 45: same key replays (one deduction); same key + different body → 422")
    void idempotency() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), kg = f.get(2);
        String k = key();

        IdempotentResult<SaleTransactionResponse> first = saleService.create(sale(line(p, kg, "5")), k);
        IdempotentResult<SaleTransactionResponse> again = saleService.create(sale(line(p, kg, "5")), k);

        assertThat(first.replayed()).isFalse();
        assertThat(again.replayed()).isTrue();
        assertThat(again.body().id()).isEqualTo(first.body().id());
        assertThat(stock(p)).isEqualByComparingTo("95000");

        assertThatThrownBy(() -> saleService.create(sale(line(p, kg, "6")), k))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(stock(p)).isEqualByComparingTo("95000");
    }

    @Test
    @DisplayName("AC 38 / 46: changing prices later does not change an earlier sale")
    void priceHistory() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), bao = f.get(1);
        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "1")));

        unitService.update(p, bao, new com.agrostore.inventory.api.dto.PackagingUnitRequest(
                "Bao 50kg", bd("50000"), true, bd("950000"), bd("1000000"), bd("0.1"), bd("0.1"), false));

        SaleTransactionResponse reloaded = saleService.findById(s.id());
        assertThat(reloaded.lineItems().get(0).unitPrice()).isEqualByComparingTo("900000.00");
        assertThat(reloaded.totalAmount()).isEqualByComparingTo("900000.00");
    }

    @Test
    @DisplayName("AC 20: invariant Σ sealed × factor ≤ stock holds after a sequence of sales")
    void invariantHolds() {
        List<Long> f = fertilizer(3);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);
        saleService.create(sale(line(p, kg, "7.5")));
        saleService.create(sale(line(p, bao, "1.3")));
        saleService.create(sale(line(p, kg, "12")));
        BigDecimal sealedBase = bd("50000").multiply(BigDecimal.valueOf(sealed(bao)));
        assertThat(sealedBase).isLessThanOrEqualTo(stock(p));
        assertThat(stock(p)).isEqualByComparingTo(bd("150000").subtract(bd("7500")).subtract(bd("65000")).subtract(bd("12000")));
    }

}
