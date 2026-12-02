package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.ProductShrinkage;
import com.agrostore.inventory.api.dto.ReceiptTotals;
import com.agrostore.inventory.api.dto.StockReceiptRequest;
import com.agrostore.inventory.api.dto.StockReceiptResponse;
import com.agrostore.inventory.domain.PackageAllocator;
import com.agrostore.inventory.domain.SalePricingCalculator;
import com.agrostore.inventory.exception.PackagingUnitMismatchException;
import com.agrostore.inventory.exception.PackagingUnitNotFoundException;
import com.agrostore.inventory.exception.ProductNotFoundException;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.ProductPackagingUnit;
import com.agrostore.inventory.persistence.StockReceipt;
import com.agrostore.inventory.repository.ProductPackagingUnitRepository;
import com.agrostore.inventory.repository.ProductRepository;
import com.agrostore.inventory.repository.StockReceiptRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Stock receiving (INV-04 amended by INV-06, BR-19…BR-25): the full received quantity becomes
 * sellable stock; 2% shrinkage is recorded on the receipt as a loss and never deducted.
 */
@Service
public class StockReceiptServiceImpl implements IStockReceiptService {

    static final BigDecimal SHRINKAGE_RATE = new BigDecimal("0.0200");

    private final ProductRepository productRepository;
    private final ProductPackagingUnitRepository packagingUnitRepository;
    private final StockReceiptRepository stockReceiptRepository;
    private final IdempotencyService idempotencyService;

    public StockReceiptServiceImpl(ProductRepository productRepository,
                                   ProductPackagingUnitRepository packagingUnitRepository,
                                   StockReceiptRepository stockReceiptRepository,
                                   IdempotencyService idempotencyService) {
        this.productRepository = productRepository;
        this.packagingUnitRepository = packagingUnitRepository;
        this.stockReceiptRepository = stockReceiptRepository;
        this.idempotencyService = idempotencyService;
    }

    /** Internal callers (seeding): same transaction rules, no idempotency. */
    @Transactional
    @Override
    public StockReceiptResponse create(StockReceiptRequest request) {
        return create(request, null).body();
    }

    @Transactional
    @Override
    public IdempotentResult<StockReceiptResponse> create(StockReceiptRequest request, String idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<Long> replay = idempotencyService.begin(
                    idempotencyKey, IdempotentEndpoint.STOCK_RECEIPT, idempotencyService.hash(request));
            if (replay.isPresent()) {
                return new IdempotentResult<>(findById(replay.get()), true);
            }
        }

        // Lock product with PESSIMISTIC_WRITE: WAC and sealed counts are updated under this lock (D11)
        Product product = productRepository.findByIdForUpdate(request.productId())
                .orElseThrow(() -> new ProductNotFoundException(request.productId()));
        // Locking read after the product lock: current sealed_count under REPEATABLE READ
        ProductPackagingUnit unit = packagingUnitRepository.findByIdForUpdate(request.packagingUnitId())
                .orElseThrow(() -> new PackagingUnitNotFoundException(request.packagingUnitId()));
        if (!unit.getProduct().getId().equals(product.getId())) {
            throw new PackagingUnitMismatchException(request.packagingUnitId(), request.productId());
        }
        if (!unit.isActive()) {
            throw new PackagingUnitNotFoundException(request.packagingUnitId());
        }

        BigDecimal oldStock = product.getStockBaseQty();
        BigDecimal oldWAC = product.getAvgCostPriceBase();
        BigDecimal factor = unit.getConversionFactor();
        BigDecimal receivedQty = request.receivedQty();
        BigDecimal purchasePricePerUnit = request.purchasePricePerUnit();

        // BR-19 / BR-20: full received quantity is sellable
        BigDecimal receivedBaseQty = receivedQty.multiply(factor).setScale(4, RoundingMode.HALF_UP);
        BigDecimal pricePerBase = purchasePricePerUnit.divide(factor, 4, RoundingMode.HALF_UP);

        // BR-21: shrinkage recorded separately, never deducted
        BigDecimal shrinkageBaseQty = receivedBaseQty.multiply(SHRINKAGE_RATE).setScale(4, RoundingMode.HALF_UP);
        BigDecimal shrinkageCost = SalePricingCalculator.money(shrinkageBaseQty.multiply(pricePerBase));

        // BR-22: WAC on the full received quantity
        BigDecimal newWAC = oldStock.signum() == 0
                ? pricePerBase
                : oldStock.multiply(oldWAC)
                        .add(receivedBaseQty.multiply(pricePerBase))
                        .divide(oldStock.add(receivedBaseQty), 4, RoundingMode.HALF_UP);

        product.addStock(receivedBaseQty);
        product.updateWAC(newWAC);

        // BR-18: whole packages of a package unit arrive sealed; fractions / measure units are loose
        if (unit.isPackage()) {
            int sealedAdded = receivedQty.setScale(0, RoundingMode.FLOOR).intValueExact();
            if (sealedAdded > 0) {
                unit.addSealed(sealedAdded);
            }
        }
        PackageAllocator.checkInvariants(InventorySnapshots.of(product,
                packagingUnitRepository.findActiveByProductIdForUpdate(product.getId())));

        StockReceipt receipt = new StockReceipt(
                product, unit, receivedQty, receivedBaseQty,
                SHRINKAGE_RATE, shrinkageBaseQty, shrinkageCost,
                purchasePricePerUnit, oldWAC, newWAC, request.notes());
        StockReceipt saved = stockReceiptRepository.saveAndFlush(receipt);

        if (idempotencyKey != null) {
            idempotencyService.complete(idempotencyKey, IdempotentEndpoint.STOCK_RECEIPT, saved.getId());
        }
        return new IdempotentResult<>(StockReceiptResponse.from(saved), false);
    }

    @Transactional(readOnly = true)
    @Override
    public StockReceiptResponse findById(Long id) {
        return stockReceiptRepository.findById(id)
                .map(StockReceiptResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Stock receipt not found: id=" + id));
    }

    @Transactional(readOnly = true)
    @Override
    public Page<StockReceiptResponse> search(Long productId, LocalDate from, LocalDate to, Pageable pageable) {
        return stockReceiptRepository.search(productId, start(from), end(to), pageable)
                .map(StockReceiptResponse::from);
    }

    @Transactional(readOnly = true)
    @Override
    public ReceiptTotals totals(Long productId, LocalDate from, LocalDate to) {
        BigDecimal cost = SalePricingCalculator.money(
                stockReceiptRepository.sumShrinkageCost(productId, start(from), end(to)));
        List<ProductShrinkage> byProduct = stockReceiptRepository
                .shrinkageByProduct(productId, start(from), end(to)).stream()
                .map(row -> new ProductShrinkage((Long) row[0], (String) row[1],
                        (BigDecimal) row[2], String.valueOf(row[3])))
                .toList();
        return new ReceiptTotals(cost, byProduct);
    }

    private static LocalDateTime start(LocalDate from) {
        return from == null ? null : from.atStartOfDay();
    }

    /** {@code to} is inclusive (whole day). */
    private static LocalDateTime end(LocalDate to) {
        return to == null ? null : to.plusDays(1).atStartOfDay();
    }
}
