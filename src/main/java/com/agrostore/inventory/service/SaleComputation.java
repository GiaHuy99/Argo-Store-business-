package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.PackEventResponse;
import com.agrostore.inventory.api.dto.PreviewEntry;
import com.agrostore.inventory.api.dto.PreviewIssue;
import com.agrostore.inventory.api.dto.PricedPartResponse;
import com.agrostore.inventory.api.dto.SaleLineItemRequest;
import com.agrostore.inventory.domain.Allocation;
import com.agrostore.inventory.domain.PackMove;
import com.agrostore.inventory.domain.PackageAllocator;
import com.agrostore.inventory.domain.PricedPart;
import com.agrostore.inventory.domain.QuantityIssue;
import com.agrostore.inventory.domain.QuantityPolicy;
import com.agrostore.inventory.domain.SalePricingCalculator;
import com.agrostore.inventory.domain.StockBreakdownFormatter;
import com.agrostore.inventory.domain.StockSnapshot;
import com.agrostore.inventory.domain.UnitSnapshot;
import com.agrostore.inventory.exception.InvalidQuantityException;
import com.agrostore.inventory.exception.InventoryBusinessException;
import com.agrostore.inventory.persistence.PackEventType;
import com.agrostore.inventory.persistence.PriceType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Runs QuantityPolicy → PricingCalculator → PackageAllocator for every requested line, in request
 * order, against a running per-product snapshot (D3). Shared by preview and confirm so both
 * apply exactly the same rules (BR-44).
 */
final class SaleComputation {

    /** One computed request line. {@code issue} is set only in preview mode. */
    record Entry(int entryIndex, SaleLineItemRequest request, UnitSnapshot unit, StockSnapshot before,
                 List<PricedPart> parts, Allocation allocation, PreviewIssue issue) {

        boolean ok() {
            return issue == null;
        }
    }

    private final Map<Long, StockSnapshot> running;
    private final boolean collectIssues;
    private final List<Entry> entries = new ArrayList<>();

    SaleComputation(Map<Long, StockSnapshot> initial, boolean collectIssues) {
        this.running = new LinkedHashMap<>(initial);
        this.collectIssues = collectIssues;
    }

    List<Entry> run(List<SaleLineItemRequest> lines) {
        for (int i = 0; i < lines.size(); i++) {
            entries.add(computeLine(i, lines.get(i)));
        }
        return entries;
    }

    Map<Long, StockSnapshot> finalSnapshots() {
        return running;
    }

    private Entry computeLine(int index, SaleLineItemRequest req) {
        StockSnapshot before = running.get(req.productId());
        UnitSnapshot unit = before.unit(req.packagingUnitId()).orElseThrow();
        try {
            Optional<QuantityIssue> qi = QuantityPolicy.check(before, unit, req.qty());
            if (qi.isPresent()) {
                throw new InvalidQuantityException(qi.get().code(), qi.get().message());
            }
            List<PricedPart> parts = SalePricingCalculator.price(unit, req.qty());
            Allocation allocation = PackageAllocator.allocate(before, unit.unitId(), req.qty());
            running.put(req.productId(), allocation.after());
            return new Entry(index, req, unit, before, parts, allocation, null);
        } catch (InventoryBusinessException e) {
            if (!collectIssues || e.getStatus() >= 500) {
                throw e;
            }
            return new Entry(index, req, unit, before, List.of(), null,
                    new PreviewIssue(e.getCode(), e.getDetail(), e.getMessage()));
        }
    }

    // ── Presentation helpers (preview) ──────────────────────────────────────

    static PreviewEntry toPreview(Entry e) {
        SaleLineItemRequest r = e.request();
        if (!e.ok()) {
            return new PreviewEntry(e.entryIndex(), r.productId(), r.packagingUnitId(), r.qty(),
                    r.qty().multiply(e.unit().factor()), List.of(), List.of(), false, "", e.issue());
        }
        Allocation a = e.allocation();
        List<PricedPartResponse> parts = e.parts().stream()
                .map(p -> new PricedPartResponse(p.priceType().name(), p.qty(), p.unitPrice(), p.subtotal()))
                .toList();
        return new PreviewEntry(e.entryIndex(), r.productId(), r.packagingUnitId(), r.qty(), a.baseQty(),
                parts, packEvents(a), fromLooseAtWholePrice(e), allocationText(e), null);
    }

    static List<PackEventResponse> packEvents(Allocation a) {
        List<PackEventResponse> events = new ArrayList<>();
        for (PackMove m : a.taken()) {
            events.add(new PackEventResponse(m.unitId(), m.unitName(), PackEventType.TAKEN.name(), m.count()));
        }
        for (PackMove m : a.opened()) {
            events.add(new PackEventResponse(m.unitId(), m.unitName(), PackEventType.OPENED.name(), m.count()));
        }
        return events;
    }

    /** BR-35: whole packages charged at whole price but (partly) served from loose/opened stock. */
    static boolean fromLooseAtWholePrice(Entry e) {
        int wholeCharged = e.parts().stream()
                .filter(p -> p.priceType() == PriceType.WHOLE)
                .mapToInt(p -> p.qty().intValue())
                .sum();
        return wholeCharged > e.allocation().sealedTakenOfRequestedUnit();
    }

    /** "Takes 2 sealed Bao 50kg and 25 Kg from the open bag", "Opens 1 × Bao 50kg", … */
    static String allocationText(Entry e) {
        Allocation a = e.allocation();
        StockSnapshot s = e.before();
        List<String> takes = new ArrayList<>();
        if (a.sealedTakenOfRequestedUnit() > 0) {
            takes.add(a.sealedTakenOfRequestedUnit() + " sealed " + e.unit().unitName());
        }
        BigDecimal fromOpen = a.takenFromLoose().add(a.takenFromOpened());
        if (fromOpen.signum() > 0) {
            takes.add(StockBreakdownFormatter.looseText(s, fromOpen) + " from the open bag");
        }
        StringBuilder sb = new StringBuilder();
        if (!takes.isEmpty()) {
            sb.append("Takes ").append(String.join(" and ", takes));
        }
        if (!a.opened().isEmpty()) {
            List<String> opened = a.opened().stream().map(m -> m.count() + " × " + m.unitName()).toList();
            sb.append(sb.isEmpty() ? "Opens " : ", opens ").append(String.join(", ", opened));
        }
        return sb.toString();
    }
}
