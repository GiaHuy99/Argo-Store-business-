package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.PreviewEntry;
import com.agrostore.inventory.api.dto.PreviewStock;
import com.agrostore.inventory.api.dto.SaleLineItemRequest;
import com.agrostore.inventory.api.dto.SaleLineItemResponse;
import com.agrostore.inventory.api.dto.SalePreviewResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.api.dto.StockBreakdownResponse;
import com.agrostore.inventory.domain.PackMove;
import com.agrostore.inventory.domain.PricedPart;
import com.agrostore.inventory.domain.SalePricingCalculator;
import com.agrostore.inventory.domain.StockBreakdownFormatter;
import com.agrostore.inventory.domain.StockSnapshot;
import com.agrostore.inventory.exception.PackagingUnitMismatchException;
import com.agrostore.inventory.exception.PackagingUnitNotFoundException;
import com.agrostore.inventory.exception.ProductNotFoundException;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.persistence.PackEventType;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.ProductPackagingUnit;
import com.agrostore.inventory.persistence.SaleLineItem;
import com.agrostore.inventory.persistence.SaleTransaction;
import com.agrostore.inventory.repository.ProductPackagingUnitRepository;
import com.agrostore.inventory.repository.ProductRepository;
import com.agrostore.inventory.repository.SaleTransactionRepository;
import com.agrostore.debt.service.ISaleDebtService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class SaleServiceImpl implements ISaleService {

    private final ProductRepository productRepository;
    private final ProductPackagingUnitRepository packagingUnitRepository;
    private final SaleTransactionRepository saleTransactionRepository;
    private final IdempotencyService idempotencyService;
    private final ISaleDebtService saleDebtService;

    public SaleServiceImpl(ProductRepository productRepository,
                           ProductPackagingUnitRepository packagingUnitRepository,
                           SaleTransactionRepository saleTransactionRepository,
                           IdempotencyService idempotencyService,
                           ISaleDebtService saleDebtService) {
        this.productRepository = productRepository;
        this.packagingUnitRepository = packagingUnitRepository;
        this.saleTransactionRepository = saleTransactionRepository;
        this.idempotencyService = idempotencyService;
        this.saleDebtService = saleDebtService;
    }

    /** Products and their active units, loaded (and locked when confirming). */
    private record Loaded(Map<Long, Product> products, Map<Long, List<ProductPackagingUnit>> units) {

        Map<Long, StockSnapshot> snapshots() {
            Map<Long, StockSnapshot> m = new LinkedHashMap<>();
            products.forEach((id, p) -> m.put(id, InventorySnapshots.of(p, units.get(id))));
            return m;
        }

        ProductPackagingUnit unit(Long productId, Long unitId) {
            return units.get(productId).stream().filter(u -> u.getId().equals(unitId)).findFirst().orElseThrow();
        }
    }

    // ── Confirm ────────────────────────────────────────────────────────────────

    /** Internal callers (seeding): same transaction rules, no idempotency. */
    @Transactional
    @Override
    public SaleTransactionResponse create(CreateSaleRequest request) {
        return create(request, null).body();
    }

    @Transactional
    @Override
    public IdempotentResult<SaleTransactionResponse> create(CreateSaleRequest request, String idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<Long> replay = idempotencyService.begin(
                    idempotencyKey, IdempotentEndpoint.SALE, idempotencyService.hash(request));
            if (replay.isPresent()) {
                return new IdempotentResult<>(findById(replay.get()), true);
            }
        }

        // D11: lock all products PESSIMISTIC_WRITE in ascending id order, then read units
        Loaded loaded = load(request.lineItems(), true);

        SaleComputation computation = new SaleComputation(loaded.snapshots(), false);
        List<SaleComputation.Entry> entries = computation.run(request.lineItems());

        String transactionRef = "SALE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        SaleTransaction transaction = new SaleTransaction(transactionRef, BigDecimal.ZERO, BigDecimal.ZERO);
        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;

        for (SaleComputation.Entry e : entries) {
            Product product = loaded.products().get(e.request().productId());
            ProductPackagingUnit unit = loaded.unit(product.getId(), e.unit().unitId());
            BigDecimal wac = product.getAvgCostPriceBase();
            SaleLineItem first = null;
            for (PricedPart part : e.parts()) {
                BigDecimal partBase = part.qty().multiply(unit.getConversionFactor());
                BigDecimal cost = partBase.multiply(wac).setScale(4, RoundingMode.HALF_UP);
                SaleLineItem line = new SaleLineItem(transaction, product, unit, part.qty(),
                        partBase.setScale(4, RoundingMode.HALF_UP), part.unitPrice(), cost, part.subtotal(),
                        e.before().effectiveSaleMode(), part.priceType(), e.entryIndex());
                transaction.addLineItem(line);
                totalAmount = totalAmount.add(part.subtotal());
                totalCost = totalCost.add(cost);
                if (first == null) {
                    first = line;
                }
            }
            // BR-18b: pack events attached to the first stored line of the entry
            for (PackMove m : e.allocation().taken()) {
                first.addPackEvent(loaded.unit(product.getId(), m.unitId()), PackEventType.TAKEN, m.count());
            }
            for (PackMove m : e.allocation().opened()) {
                first.addPackEvent(loaded.unit(product.getId(), m.unitId()), PackEventType.OPENED, m.count());
            }
        }

        // Apply final stock + sealed counts (invariants re-checked inside the entities / allocator)
        computation.finalSnapshots().forEach((productId, after) ->
                InventorySnapshots.apply(after, loaded.products().get(productId), loaded.units().get(productId)));

        transaction.setTotals(SalePricingCalculator.money(totalAmount), SalePricingCalculator.money(totalCost));
        SaleTransaction saved = saleTransactionRepository.saveAndFlush(transaction);

        // DEBT-01 / DEBT-05: store credit, cash, then debt — the customer is locked here,
        // i.e. after the product locks taken by load(..., true) above (D12).
        saleDebtService.settleSale(saved, request.customerId(), request.amountPaid(),
                request.paymentMethod(), request.dueDate(), request.creditOverrideReason());

        if (idempotencyKey != null) {
            idempotencyService.complete(idempotencyKey, IdempotentEndpoint.SALE, saved.getId());
        }
        List<SaleLineItemResponse> lines = saved.getLineItems().stream().map(SaleLineItemResponse::from).toList();
        return new IdempotentResult<>(SaleTransactionResponse.from(saved, lines), false);
    }

    // ── Preview ────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    @Override
    public SalePreviewResponse preview(CreateSaleRequest request) {
        Loaded loaded = load(request.lineItems(), false);
        SaleComputation computation = new SaleComputation(loaded.snapshots(), true);
        List<SaleComputation.Entry> entries = computation.run(request.lineItems());

        List<PreviewEntry> previewEntries = entries.stream().map(SaleComputation::toPreview).toList();
        BigDecimal total = entries.stream()
                .flatMap(e -> e.parts().stream())
                .map(PricedPart::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean canConfirm = entries.stream().allMatch(SaleComputation.Entry::ok);

        List<PreviewStock> stockAfter = new ArrayList<>();
        for (Long productId : distinctInRequestOrder(request.lineItems())) {
            stockAfter.add(new PreviewStock(productId, StockBreakdownResponse.from(
                    StockBreakdownFormatter.breakdown(computation.finalSnapshots().get(productId)))));
        }
        BigDecimal previewTotal = SalePricingCalculator.money(total);
        return new SalePreviewResponse(canConfirm, previewEntries, previewTotal, stockAfter,
                saleDebtService.creditCheck(request.customerId(), previewTotal));
    }

    // ── Queries ────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    @Override
    public Page<SaleTransactionResponse> search(Long customerId, boolean unpaidOnly, Pageable pageable) {
        return saleTransactionRepository.search(customerId, unpaidOnly, pageable)
                .map(t -> SaleTransactionResponse.from(t, List.of()));
    }

    @Transactional(readOnly = true)
    @Override
    public SaleTransactionResponse findById(Long id) {
        SaleTransaction transaction = saleTransactionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Sale not found: id=" + id));
        List<SaleLineItemResponse> lineItemResponses = transaction.getLineItems().stream()
                .sorted(Comparator.comparing(SaleLineItem::getEntryIndex).thenComparing(SaleLineItem::getId))
                .map(SaleLineItemResponse::from)
                .toList();
        return SaleTransactionResponse.from(transaction, lineItemResponses);
    }

    // ── Loading ────────────────────────────────────────────────────────────────

    private Loaded load(List<SaleLineItemRequest> lines, boolean lock) {
        Map<Long, Product> products = new LinkedHashMap<>();
        for (Long productId : new TreeSet<>(lines.stream().map(SaleLineItemRequest::productId).toList())) {
            Product p = (lock ? productRepository.findByIdForUpdate(productId) : productRepository.findById(productId))
                    .orElseThrow(() -> new ProductNotFoundException(productId));
            products.put(productId, p);
        }
        Map<Long, List<ProductPackagingUnit>> units = new LinkedHashMap<>();
        for (Long productId : products.keySet()) {
            units.put(productId, lock
                    ? packagingUnitRepository.findActiveByProductIdForUpdate(productId)
                    : packagingUnitRepository.findByProductIdAndIsActiveTrue(productId));
        }
        for (SaleLineItemRequest req : lines) {
            boolean activeUnitOfProduct = units.get(req.productId()).stream()
                    .anyMatch(u -> u.getId().equals(req.packagingUnitId()));
            if (!activeUnitOfProduct) {
                ProductPackagingUnit unit = packagingUnitRepository.findById(req.packagingUnitId())
                        .orElseThrow(() -> new PackagingUnitNotFoundException(req.packagingUnitId()));
                if (!unit.getProduct().getId().equals(req.productId())) {
                    throw new PackagingUnitMismatchException(req.packagingUnitId(), req.productId());
                }
                throw new PackagingUnitNotFoundException(req.packagingUnitId()); // inactive
            }
        }
        return new Loaded(products, units);
    }

    private static List<Long> distinctInRequestOrder(List<SaleLineItemRequest> lines) {
        return lines.stream().map(SaleLineItemRequest::productId).distinct().toList();
    }

}
