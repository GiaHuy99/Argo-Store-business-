package com.agrostore.inventory.domain;

import com.agrostore.inventory.exception.InsufficientStockException;
import com.agrostore.inventory.exception.InventoryInvariantException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Decides where stock for one sale entry physically comes from (BR-16).
 * <ol>
 *   <li>Whole sealed packs of the requested package unit.</li>
 *   <li>Existing loose stock (opened-package priority).</li>
 *   <li>Open the smallest sealed package that covers the shortfall; if none, open the largest and repeat.</li>
 * </ol>
 * Pure function: never mutates its input.
 */
public final class PackageAllocator {

    private PackageAllocator() {
    }

    public static Allocation allocate(StockSnapshot s, Long unitId, BigDecimal qty) {
        UnitSnapshot requested = s.unit(unitId)
                .orElseThrow(() -> new InventoryInvariantException(
                        "Unit " + unitId + " is not an active unit of product " + s.productId()));
        checkInvariants(s);

        BigDecimal b = qty.multiply(requested.factor());
        if (b.compareTo(s.stockBaseQty()) > 0) {
            throw new InsufficientStockException(s.productName(), s.stockBaseQty());
        }

        Map<Long, Integer> sealed = new LinkedHashMap<>();
        for (UnitSnapshot u : s.units()) {
            sealed.put(u.unitId(), u.isPackage() ? u.sealedCount() : 0);
        }
        BigDecimal loose = s.looseQty();

        // 1. Whole sealed packs of the requested unit
        int k = 0;
        if (requested.isPackage()) {
            int wholeRequested = qty.setScale(0, RoundingMode.FLOOR).intValueExact();
            k = Math.min(wholeRequested, sealed.get(unitId));
            sealed.put(unitId, sealed.get(unitId) - k);
        }
        BigDecimal r = b.subtract(requested.factor().multiply(BigDecimal.valueOf(k)));

        // 2. Loose first
        BigDecimal fromLoose = r.min(loose);
        r = r.subtract(fromLoose);

        // 3. Open as few packages as possible
        Map<Long, Integer> openedCounts = new LinkedHashMap<>();
        BigDecimal fromOpened = BigDecimal.ZERO;
        while (r.signum() > 0) {
            UnitSnapshot toOpen = pickPackageToOpen(s.units(), sealed, r);
            if (toOpen == null) {
                throw new InventoryInvariantException(
                        "No sealed package left to cover " + r + " for product " + s.productId());
            }
            sealed.put(toOpen.unitId(), sealed.get(toOpen.unitId()) - 1);
            openedCounts.merge(toOpen.unitId(), 1, Integer::sum);
            BigDecimal take = r.min(toOpen.factor());
            fromOpened = fromOpened.add(take);
            r = r.subtract(take);
        }

        List<UnitSnapshot> newUnits = new ArrayList<>();
        for (UnitSnapshot u : s.units()) {
            newUnits.add(u.withSealedCount(sealed.get(u.unitId())));
        }
        StockSnapshot after = new StockSnapshot(s.productId(), s.productName(), s.baseUnit(), s.saleMode(),
                s.stockBaseQty().subtract(b), newUnits);
        checkInvariants(after);

        List<PackMove> taken = k > 0
                ? List.of(new PackMove(unitId, requested.unitName(), k))
                : List.of();
        List<PackMove> opened = new ArrayList<>();
        openedCounts.forEach((id, n) -> opened.add(new PackMove(id, s.unit(id).orElseThrow().unitName(), n)));

        return new Allocation(b, k, fromLoose, fromOpened, taken, List.copyOf(opened), after);
    }

    /** Smallest sealed package with factor ≥ shortfall; else the largest sealed package. Ties → lowest id. */
    private static UnitSnapshot pickPackageToOpen(List<UnitSnapshot> units, Map<Long, Integer> sealed,
                                                  BigDecimal shortfall) {
        List<UnitSnapshot> candidates = units.stream()
                .filter(UnitSnapshot::isPackage)
                .filter(u -> sealed.get(u.unitId()) > 0)
                .toList();
        if (candidates.isEmpty()) {
            return null;
        }
        Comparator<UnitSnapshot> byFactorThenId = Comparator.comparing(UnitSnapshot::factor)
                .thenComparing(UnitSnapshot::unitId);
        return candidates.stream()
                .filter(u -> u.factor().compareTo(shortfall) >= 0)
                .min(byFactorThenId)
                .orElseGet(() -> candidates.stream()
                        .max(Comparator.comparing(UnitSnapshot::factor)
                                .thenComparing(UnitSnapshot::unitId, Comparator.reverseOrder()))
                        .orElseThrow());
    }

    /** sealed ≥ 0, stock ≥ 0, Σ sealed × factor ≤ stock (BR-13, BR-43). */
    public static void checkInvariants(StockSnapshot s) {
        if (s.stockBaseQty().signum() < 0) {
            throw new InventoryInvariantException("Negative stock for product " + s.productId());
        }
        for (UnitSnapshot u : s.units()) {
            if (u.sealedCount() < 0) {
                throw new InventoryInvariantException("Negative sealed count on unit " + u.unitId());
            }
            if (!u.isPackage() && u.sealedCount() != 0) {
                throw new InventoryInvariantException("Measure unit " + u.unitId() + " has sealed packages");
            }
        }
        if (s.looseQty().signum() < 0) {
            throw new InventoryInvariantException(
                    "Sealed packages exceed stock balance for product " + s.productId());
        }
    }
}
