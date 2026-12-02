package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.SaleLineItemResponse;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.exception.InvalidQuantityException;
import com.agrostore.inventory.exception.InvalidReturnException;
import com.agrostore.inventory.it.InventoryIntegrationTestBase;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Returns (BR-11, BR-18a, BR-37, BR-45, D5). */
class ReturnServiceImplTest extends InventoryIntegrationTestBase {

    private SaleReturnResponse ret(SaleTransactionResponse s, SaleLineItemResponse l, String qty, int sealed) {
        return returnService.create(new CreateReturnRequest(s.id(), l.id(), bd(qty), sealed, "test"));
    }

    @Test
    @DisplayName("AC 6: partial line — 0.5 kg ok, 0.25 kg off step (400), exceeding remainder (422)")
    void partialReturns() {
        List<Long> f = fertilizer(1);
        Long p = f.get(0), kg = f.get(2);
        SaleTransactionResponse s = saleService.create(sale(line(p, kg, "2.5")));
        SaleLineItemResponse l = s.lineItems().get(0);

        SaleReturnResponse r = ret(s, l, "0.5", 0);
        assertThat(r.baseQtyRestored()).isEqualByComparingTo("500");
        assertThat(r.refundAmount()).isEqualByComparingTo("10000.00");

        assertThatThrownBy(() -> ret(s, l, "0.25", 0)).isInstanceOf(InvalidQuantityException.class);
        assertThatThrownBy(() -> ret(s, l, "2.1", 0)).isInstanceOf(InvalidReturnException.class);
    }

    @Test
    @DisplayName("AC 19 + 47: 2 bags returned, 1 still sealed → sealed +1, loose +50 kg, stock +100 kg")
    void sealedAndOpenedReturn() {
        List<Long> f = fertilizer(3);
        Long p = f.get(0), bao = f.get(1);
        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "2")));
        assertThat(sealed(bao)).isEqualTo(1);

        SaleReturnResponse r = ret(s, s.lineItems().get(0), "2", 1);

        assertThat(r.restoredSealedCount()).isEqualTo(1);
        assertThat(r.refundAmount()).isEqualByComparingTo("1800000.00");
        assertThat(sealed(bao)).isEqualTo(2);
        assertThat(stock(p)).isEqualByComparingTo("150000");
        assertThat(display(p)).isEqualTo("2 × Bao 50kg + 50 Kg loose");
    }

    @Test
    @DisplayName("D5: sealedPackageCount capped by whole packages returned and left on the line")
    void sealedCap() {
        List<Long> f = fertilizer(3);
        Long p = f.get(0), bao = f.get(1), kg = f.get(2);
        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "2")));
        SaleLineItemResponse l = s.lineItems().get(0);

        assertThatThrownBy(() -> ret(s, l, "1", 2)).isInstanceOf(InvalidReturnException.class);

        SaleTransactionResponse loose = saleService.create(sale(line(p, kg, "5")));
        assertThatThrownBy(() -> ret(loose, loose.lineItems().get(0), "5", 1))
                .isInstanceOf(InvalidReturnException.class);
    }

    @Test
    @DisplayName("AC 46: refund uses the price at the time of sale")
    void refundAtSnapshotPrice() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), bao = f.get(1);
        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "1")));
        unitService.update(p, bao, new com.agrostore.inventory.api.dto.PackagingUnitRequest(
                "Bao 50kg", bd("50000"), true, bd("950000"), bd("1000000"), bd("0.1"), bd("0.1"), false));

        assertThat(ret(s, s.lineItems().get(0), "1", 1).refundAmount()).isEqualByComparingTo("900000.00");
    }

    @Test
    @DisplayName("Review MAJOR-1: return restores the line's base qty even if the unit's size was edited after the sale")
    void returnUsesLineRatioAfterFactorChange() {
        List<Long> f = fertilizer(1);
        Long p = f.get(0), bao = f.get(1);
        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "1")));
        assertThat(sealed(bao)).isEqualTo(0);
        java.math.BigDecimal before = stock(p);

        // owner re-sizes the (now empty) unit to 25 kg
        unitService.update(p, bao, new com.agrostore.inventory.api.dto.PackagingUnitRequest(
                "Bao 50kg", bd("25000"), true, bd("900000"), bd("1000000"), bd("0.1"), bd("0.1"), false));

        SaleLineItemResponse l = s.lineItems().get(0);
        assertThatThrownBy(() -> ret(s, l, "1", 1)).isInstanceOf(InvalidReturnException.class);

        SaleReturnResponse r = ret(s, l, "1", 0);
        assertThat(r.baseQtyRestored()).isEqualByComparingTo("50000");
        assertThat(stock(p)).isEqualByComparingTo(before.add(bd("50000")));
        assertThat(sealed(bao)).isEqualTo(0);
    }

    @Test
    @DisplayName("WHOLE_UNIT line: fractional return rejected")
    void wholeLineIntegers() {
        Long p = product(BaseUnit.GRAM, SaleMode.WHOLE_UNIT);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "900000", null);
        receive(p, bao, "2", "700000");
        SaleTransactionResponse s = saleService.create(sale(line(p, bao, "2")));
        assertThatThrownBy(() -> ret(s, s.lineItems().get(0), "0.5", 0)).isInstanceOf(InvalidQuantityException.class);
    }

    @Test
    @DisplayName("AC 45: idempotent return — retry restores stock once")
    void idempotentReturn() {
        List<Long> f = fertilizer(2);
        Long p = f.get(0), kg = f.get(2);
        SaleTransactionResponse s = saleService.create(sale(line(p, kg, "10")));
        CreateReturnRequest req = new CreateReturnRequest(s.id(), s.lineItems().get(0).id(), bd("2"), 0, null);
        String k = key();
        returnService.create(req, k);
        IdempotentResult<SaleReturnResponse> again = returnService.create(req, k);
        assertThat(again.replayed()).isTrue();
        assertThat(stock(p)).isEqualByComparingTo("92000");
    }
}
