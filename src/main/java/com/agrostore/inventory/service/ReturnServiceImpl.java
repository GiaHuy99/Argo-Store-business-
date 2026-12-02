package com.agrostore.inventory.service;

import com.agrostore.debt.service.IDebtReturnService;
import com.agrostore.debt.service.IDebtReturnService.ReturnDebtEffect;
import com.agrostore.debt.service.IDebtReturnService.ReturnRef;
import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import com.agrostore.inventory.domain.PackageAllocator;
import com.agrostore.inventory.domain.QuantityIssue;
import com.agrostore.inventory.domain.QuantityPolicy;
import com.agrostore.inventory.domain.SalePricingCalculator;
import com.agrostore.inventory.exception.InvalidQuantityException;
import com.agrostore.inventory.exception.InvalidReturnException;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.persistence.PriceType;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.ProductPackagingUnit;
import com.agrostore.inventory.persistence.SaleLineItem;
import com.agrostore.inventory.persistence.SaleReturn;
import com.agrostore.inventory.persistence.SaleTransaction;
import com.agrostore.inventory.repository.ProductPackagingUnitRepository;
import com.agrostore.inventory.repository.ProductRepository;
import com.agrostore.inventory.repository.SaleReturnRepository;
import com.agrostore.inventory.repository.SaleTransactionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Returns (INV-05 amended by INV-06: BR-11, BR-18a, BR-37, BR-45). Validates against the sale line's
 * snapshot (mode, price type, unit price), restores stock, and restores sealed packages only for the
 * number the cashier declared still sealed.
 */
@Service
public class ReturnServiceImpl implements IReturnService {

    private final SaleTransactionRepository saleTransactionRepository;
    private final SaleReturnRepository saleReturnRepository;
    private final ProductRepository productRepository;
    private final ProductPackagingUnitRepository packagingUnitRepository;
    private final IdempotencyService idempotencyService;
    private final IDebtReturnService debtReturnService;

    public ReturnServiceImpl(SaleTransactionRepository saleTransactionRepository,
                             SaleReturnRepository saleReturnRepository,
                             ProductRepository productRepository,
                             ProductPackagingUnitRepository packagingUnitRepository,
                             IdempotencyService idempotencyService,
                             IDebtReturnService debtReturnService) {
        this.saleTransactionRepository = saleTransactionRepository;
        this.saleReturnRepository = saleReturnRepository;
        this.productRepository = productRepository;
        this.packagingUnitRepository = packagingUnitRepository;
        this.idempotencyService = idempotencyService;
        this.debtReturnService = debtReturnService;
    }

    /** Internal callers (seeding): same transaction rules, no idempotency. */
    @Transactional
    @Override
    public SaleReturnResponse create(CreateReturnRequest request) {
        return create(request, null).body();
    }

    @Transactional
    @Override
    public IdempotentResult<SaleReturnResponse> create(CreateReturnRequest request, String idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<Long> replay = idempotencyService.begin(
                    idempotencyKey, IdempotentEndpoint.RETURN, idempotencyService.hash(request));
            if (replay.isPresent()) {
                return new IdempotentResult<>(findById(replay.get()), true);
            }
        }

        // 1. Lock the sale (serialises returns of the same sale)
        SaleTransaction transaction = saleTransactionRepository.findByIdForUpdate(request.originalSaleId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Sale not found: id=" + request.originalSaleId()));

        // 2. Line must belong to the sale
        SaleLineItem lineItem = transaction.getLineItems().stream()
                .filter(li -> li.getId().equals(request.lineItemId()))
                .findFirst()
                .orElseThrow(() -> new InvalidReturnException(
                        "Line item " + request.lineItemId()
                        + " not found in sale " + request.originalSaleId()));
        // Lock the product before touching unit state (lock order sale → product; sales never lock
        // sale rows). Units are read with a locking read after it, so sealed counts are current.
        Product product = productRepository.findByIdForUpdate(lineItem.getProduct().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Product not found: id=" + lineItem.getProduct().getId()));
        ProductPackagingUnit unit = packagingUnitRepository.findByIdForUpdate(lineItem.getPackagingUnit().getId())
                .orElseThrow();
        BigDecimal returnQty = request.returnQty();

        // 3. Quantity rules of the original line (BR-11)
        Optional<QuantityIssue> qi = QuantityPolicy.checkReturn(lineItem.getSaleMode(), lineItem.getPriceType(),
                InventorySnapshots.unit(unit), returnQty);
        if (qi.isPresent()) {
            throw new InvalidQuantityException(qi.get().code(), qi.get().message());
        }

        // 4. Cannot return more than remains on the line
        List<SaleReturn> priorReturns = saleReturnRepository.findByLineItemId(request.lineItemId());
        BigDecimal alreadyReturned = priorReturns.stream()
                .map(SaleReturn::getReturnQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal maxAllowed = lineItem.getQty().subtract(alreadyReturned);
        if (returnQty.compareTo(maxAllowed) > 0) {
            throw new InvalidReturnException(
                    "Return qty " + returnQty.stripTrailingZeros().toPlainString()
                    + " exceeds remaining returnable qty " + maxAllowed.stripTrailingZeros().toPlainString()
                    + " for line item " + request.lineItemId());
        }

        // 5. Sealed packages (D5, BR-45)
        int sealed = request.sealedPackageCountOrZero();
        if (sealed > 0) {
            if (lineItem.getPriceType() != PriceType.WHOLE || !unit.isPackage() || !unit.isActive()) {
                throw new InvalidReturnException(
                        "Only whole packages of an active package unit can be returned sealed");
            }
            if (unit.getConversionFactor().compareTo(lineItem.getBaseQtyDeducted()
                    .divide(lineItem.getQty(), 4, RoundingMode.HALF_UP)) != 0) {
                throw new InvalidReturnException("The package size of '" + unit.getUnitName()
                        + "' has changed since this sale; return these packages as loose stock (sealedPackageCount = 0)");
            }
            int wholeReturned = returnQty.setScale(0, RoundingMode.FLOOR).intValueExact();
            int wholeOnLine = lineItem.getQty().setScale(0, RoundingMode.FLOOR).intValueExact();
            long sealedAlready = saleReturnRepository.sumRestoredSealedByLineItemId(lineItem.getId());
            if (sealed > wholeReturned || sealedAlready + sealed > wholeOnLine) {
                throw new InvalidReturnException("sealedPackageCount " + sealed
                        + " is more than the whole packages being returned (" + wholeReturned
                        + ") or left on the line (" + (wholeOnLine - sealedAlready) + ")");
            }
        }

        // 6. Restore stock (product locked above). Use the line's own base-per-unit ratio, not the unit's
        //    current factor, so a later factor edit can't change how much stock a return puts back (BR-45).
        BigDecimal baseQtyRestored = returnQty.multiply(lineItem.getBaseQtyDeducted())
                .divide(lineItem.getQty(), 4, RoundingMode.HALF_UP);
        product.addStock(baseQtyRestored);
        if (sealed > 0) {
            unit.addSealed(sealed);
        }
        PackageAllocator.checkInvariants(InventorySnapshots.of(product,
                packagingUnitRepository.findActiveByProductIdForUpdate(product.getId())));

        // 7. Refund at the line's snapshot price (BR-37)
        BigDecimal refund = SalePricingCalculator.money(returnQty.multiply(lineItem.getUnitPrice()));
        SaleReturn saved = saleReturnRepository.saveAndFlush(new SaleReturn(
                transaction, lineItem, returnQty, baseQtyRestored, sealed, refund, request.reason()));

        // 8. Sale status
        if (saleTransactionRepository.isFullyReturned(transaction.getId())) {
            transaction.markFullyReturned();
        } else {
            transaction.markPartiallyReturned();
        }

        // 9. DEBT-08: pay this sale's debt down before any cash leaves the drawer — principal
        //    only, capped at that debt's remaining principal, the excess as cash. Interest is
        //    never touched, not even by a full return (D18).
        ReturnDebtEffect effect = debtReturnService.applyReturnCredit(transaction.getId(),
                saved.getId(), refund, saved.getReturnedAt());

        if (idempotencyKey != null) {
            idempotencyService.complete(idempotencyKey, IdempotentEndpoint.RETURN, saved.getId());
        }
        return new IdempotentResult<>(SaleReturnResponse.from(saved, effect), false);
    }

    @Transactional(readOnly = true)
    @Override
    public SaleReturnResponse findById(Long id) {
        return saleReturnRepository.findById(id)
                .map(this::describe)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Return not found: id=" + id));
    }

    @Transactional(readOnly = true)
    @Override
    public Page<SaleReturnResponse> search(Long saleId, Pageable pageable) {
        Page<SaleReturn> page = (saleId != null)
                ? saleReturnRepository.findByOriginalSaleId(saleId, pageable)
                : saleReturnRepository.findAllWithSaleAndLine(pageable);
        // HIGH-4: the DEBT-08 fields are read for the whole page in two queries. Calling
        // describe(...) per row ran two queries plus a lazy sale load for each one, so a
        // 200-row page issued 400-600 queries where it used to issue one.
        List<ReturnRef> refs = page.getContent().stream()
                .map(r -> new ReturnRef(r.getId(), r.getOriginalSale().getId(),
                        r.getRefundAmount()))
                .toList();
        Map<Long, ReturnDebtEffect> effects = debtReturnService.describeAll(refs);
        return page.map(r -> SaleReturnResponse.from(r, effects.getOrDefault(r.getId(),
                new ReturnDebtEffect(BigDecimal.ZERO, r.getRefundAmount(), BigDecimal.ZERO))));
    }

    /** Reads back what this return did to the debt (DEBT-08) instead of recomputing it. */
    private SaleReturnResponse describe(SaleReturn saleReturn) {
        return SaleReturnResponse.from(saleReturn, debtReturnService.describe(saleReturn.getId(),
                saleReturn.getOriginalSale().getId(), saleReturn.getRefundAmount()));
    }
}
