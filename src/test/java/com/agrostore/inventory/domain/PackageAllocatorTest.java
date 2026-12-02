package com.agrostore.inventory.domain;

import com.agrostore.inventory.exception.InsufficientStockException;
import com.agrostore.inventory.exception.InventoryInvariantException;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.agrostore.inventory.domain.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PackageAllocatorTest {

    private static String display(StockSnapshot s) {
        return StockBreakdownFormatter.breakdown(s).display();
    }

    @Test
    @DisplayName("AC 11: owner's example — open one bag, then keep using the opened bag")
    void opensOneBagThenUsesLooseFirst() {
        StockSnapshot s = fertilizer("150000", 3);

        Allocation a1 = PackageAllocator.allocate(s, KG, bd("5"));
        assertThat(a1.opened()).containsExactly(new PackMove(BAO50, "Bao 50kg", 1));
        assertThat(display(a1.after())).isEqualTo("2 × Bao 50kg + 45 Kg loose");

        Allocation a2 = PackageAllocator.allocate(a1.after(), KG, bd("10"));
        assertThat(a2.opened()).isEmpty();
        assertThat(display(a2.after())).isEqualTo("2 × Bao 50kg + 35 Kg loose");

        Allocation a3 = PackageAllocator.allocate(a2.after(), KG, bd("5"));
        assertThat(a3.opened()).isEmpty();
        assertThat(display(a3.after())).isEqualTo("2 × Bao 50kg + 30 Kg loose");
        assertThat(a3.after().unit(BAO50).orElseThrow().sealedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("AC 12: loose short by 10 kg → opens exactly one bag")
    void shortfallOpensExactlyOneBag() {
        Allocation a = PackageAllocator.allocate(fertilizer("130000", 2), KG, bd("40"));
        assertThat(a.takenFromLoose()).isEqualByComparingTo("30000");
        assertThat(a.opened()).containsExactly(new PackMove(BAO50, "Bao 50kg", 1));
        assertThat(display(a.after())).isEqualTo("1 × Bao 50kg + 40 Kg loose");
    }

    @Test
    @DisplayName("AC 13: opens the smallest package that covers the shortfall")
    void opensSmallestCoveringPackage() {
        StockSnapshot rice = product(SaleMode.PARTIAL, BaseUnit.GRAM, "32000", bao25(1), bao5(1), kg());
        Allocation a = PackageAllocator.allocate(rice, KG, bd("3"));
        assertThat(a.opened()).containsExactly(new PackMove(BAO5, "Bao 5kg", 1));
        assertThat(display(a.after())).isEqualTo("1 × Bao 25kg + 4 Kg loose");
    }

    @Test
    @DisplayName("AC 14: no single package covers the shortfall → open largest repeatedly")
    void opensLargestRepeatedly() {
        StockSnapshot s = product(SaleMode.PARTIAL, BaseUnit.GRAM, "16000", bao5(3), kg());
        Allocation a = PackageAllocator.allocate(s, KG, bd("12"));
        assertThat(a.opened()).containsExactly(new PackMove(BAO5, "Bao 5kg", 3));
        assertThat(display(a.after())).isEqualTo("4 Kg loose");
    }

    @Test
    @DisplayName("AC 15: whole-package sale takes a sealed pack, loose untouched")
    void wholePackageTakesSealed() {
        Allocation a = PackageAllocator.allocate(fertilizer("130000", 2), BAO50, bd("1"));
        assertThat(a.taken()).containsExactly(new PackMove(BAO50, "Bao 50kg", 1));
        assertThat(a.opened()).isEmpty();
        assertThat(display(a.after())).isEqualTo("1 × Bao 50kg + 30 Kg loose");
    }

    @Test
    @DisplayName("AC 16: whole-package sale with no sealed pack left → served from loose")
    void wholePackageFromLoose() {
        Allocation a = PackageAllocator.allocate(fertilizer("60000", 0), BAO50, bd("1"));
        assertThat(a.sealedTakenOfRequestedUnit()).isZero();
        assertThat(a.takenFromLoose()).isEqualByComparingTo("50000");
        assertThat(display(a.after())).isEqualTo("10 Kg loose");
    }

    @Test
    @DisplayName("AC 17: half a package opens one package")
    void halfPackageOpensOne() {
        Allocation a = PackageAllocator.allocate(fertilizer("100000", 2), BAO50, bd("0.5"));
        assertThat(a.baseQty()).isEqualByComparingTo("25000");
        assertThat(a.opened()).containsExactly(new PackMove(BAO50, "Bao 50kg", 1));
        assertThat(display(a.after())).isEqualTo("1 × Bao 50kg + 25 Kg loose");
    }

    @Test
    @DisplayName("AC 34 allocation: 2.5 bags with 2 sealed + 50 kg loose")
    void mixedWholeAndPartial() {
        Allocation a = PackageAllocator.allocate(fertilizer("150000", 2), BAO50, bd("2.5"));
        assertThat(a.sealedTakenOfRequestedUnit()).isEqualTo(2);
        assertThat(a.takenFromLoose()).isEqualByComparingTo("25000");
        assertThat(a.opened()).isEmpty();
        assertThat(display(a.after())).isEqualTo("25 Kg loose");
    }

    @Test
    @DisplayName("AC 21: total governs — 81 kg of 80 kg fails, 80 kg empties the stock")
    void totalGoverns() {
        StockSnapshot s = fertilizer("80000", 1);
        assertThatThrownBy(() -> PackageAllocator.allocate(s, KG, bd("81")))
                .isInstanceOf(InsufficientStockException.class);
        Allocation a = PackageAllocator.allocate(s, KG, bd("80"));
        assertThat(display(a.after())).isEqualTo("Out of stock");
        assertThat(a.after().unit(BAO50).orElseThrow().sealedCount()).isZero();
    }

    @Test
    @DisplayName("Input snapshot is never mutated")
    void pure() {
        StockSnapshot s = fertilizer("150000", 3);
        PackageAllocator.allocate(s, KG, bd("5"));
        assertThat(s.stockBaseQty()).isEqualByComparingTo("150000");
        assertThat(s.unit(BAO50).orElseThrow().sealedCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("Broken invariant (sealed exceeds stock) is rejected")
    void invariant() {
        StockSnapshot broken = fertilizer("40000", 1);
        assertThatThrownBy(() -> PackageAllocator.allocate(broken, KG, bd("1")))
                .isInstanceOf(InventoryInvariantException.class);
    }
}
