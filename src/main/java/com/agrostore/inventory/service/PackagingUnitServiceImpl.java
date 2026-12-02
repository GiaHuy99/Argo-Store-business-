package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.PackagingUnitRequest;
import com.agrostore.inventory.api.dto.PackagingUnitResponse;
import com.agrostore.inventory.exception.PackagingUnitMismatchException;
import com.agrostore.inventory.exception.PackagingUnitNotFoundException;
import com.agrostore.inventory.exception.PriceNotConfiguredException;
import com.agrostore.inventory.exception.ProductNotFoundException;
import com.agrostore.inventory.exception.UnitHasSealedStockException;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.ProductPackagingUnit;
import com.agrostore.inventory.persistence.SaleMode;
import com.agrostore.inventory.repository.ProductPackagingUnitRepository;
import com.agrostore.inventory.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class PackagingUnitServiceImpl implements IPackagingUnitService {

    private final ProductRepository productRepository;
    private final ProductPackagingUnitRepository packagingUnitRepository;

    public PackagingUnitServiceImpl(ProductRepository productRepository,
                                    ProductPackagingUnitRepository packagingUnitRepository) {
        this.productRepository = productRepository;
        this.packagingUnitRepository = packagingUnitRepository;
    }

    @Transactional(readOnly = true)
    @Override
    public List<PackagingUnitResponse> findByProduct(Long productId) {
        productRepository.findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        return packagingUnitRepository.findByProductIdAndIsActiveTrue(productId).stream()
                .map(PackagingUnitResponse::from)
                .toList();
    }

    @Transactional
    @Override
    public PackagingUnitResponse create(Long productId, PackagingUnitRequest request) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        Rules rules = validate(product, request);

        if (Boolean.TRUE.equals(request.isDefault())) {
            packagingUnitRepository.findByProductIdAndIsActiveTrue(productId)
                    .forEach(ProductPackagingUnit::clearDefault);
        }

        ProductPackagingUnit unit = new ProductPackagingUnit(
                product, request.unitName(), request.conversionFactor(), request.isPackage(),
                request.wholePackagePrice(), request.partialPrice(),
                rules.minSaleQty(), rules.qtyStep(), request.isDefault());
        ProductPackagingUnit saved = packagingUnitRepository.save(unit);
        return PackagingUnitResponse.from(saved);
    }

    @Transactional
    @Override
    public PackagingUnitResponse update(Long productId, Long unitId, PackagingUnitRequest request) {
        // Lock the product: sealed_count changes are only safe under the product lock (D11).
        Product product = productRepository.findByIdForUpdate(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        ProductPackagingUnit unit = packagingUnitRepository.findByIdForUpdate(unitId)
                .orElseThrow(() -> new PackagingUnitNotFoundException(unitId));
        if (!unit.getProduct().getId().equals(productId)) {
            throw new PackagingUnitMismatchException(unitId, productId);
        }
        Rules rules = validate(product, request);

        if (unit.getSealedCount() > 0) {
            boolean packageFlagChanged = !request.isPackage();
            boolean factorChanged = unit.getConversionFactor().compareTo(request.conversionFactor()) != 0;
            if (packageFlagChanged || factorChanged) {
                throw new UnitHasSealedStockException(unit.getUnitName(), unit.getSealedCount());
            }
        }

        if (Boolean.TRUE.equals(request.isDefault())) {
            packagingUnitRepository.findByProductIdAndIsActiveTrue(productId).stream()
                    .filter(u -> !u.getId().equals(unitId))
                    .forEach(ProductPackagingUnit::clearDefault);
        }

        unit.update(request.unitName(), request.conversionFactor(), request.isPackage(),
                request.wholePackagePrice(), request.partialPrice(),
                rules.minSaleQty(), rules.qtyStep(), request.isDefault());
        return PackagingUnitResponse.from(unit);
    }

    @Transactional
    @Override
    public void delete(Long productId, Long unitId) {
        productRepository.findByIdForUpdate(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        ProductPackagingUnit unit = packagingUnitRepository.findByIdForUpdate(unitId)
                .orElseThrow(() -> new PackagingUnitNotFoundException(unitId));
        if (unit.getSealedCount() > 0) {
            // Sealed stock in a hidden unit would disappear from the breakdown.
            throw new UnitHasSealedStockException(unit.getUnitName(), unit.getSealedCount());
        }
        // Soft-delete to preserve referential integrity with receipts and sales
        unit.deactivate();
    }

    private record Rules(BigDecimal minSaleQty, BigDecimal qtyStep) {
    }

    /** BR-32 required prices; BR-3 min/step for PARTIAL products. */
    private static Rules validate(Product product, PackagingUnitRequest r) {
        boolean partialProduct = product.getSaleMode() == SaleMode.PARTIAL;
        if (Boolean.TRUE.equals(r.isPackage()) && r.wholePackagePrice() == null) {
            throw new PriceNotConfiguredException(
                    "A sealed package unit needs a whole package price ('" + r.unitName() + "')");
        }
        if ((!Boolean.TRUE.equals(r.isPackage()) || partialProduct) && r.partialPrice() == null) {
            throw new PriceNotConfiguredException(
                    "Unit '" + r.unitName() + "' needs a partial price"
                            + (partialProduct ? " because the product is sold by measure" : ""));
        }
        if (!partialProduct) {
            return new Rules(r.minSaleQty(), r.qtyStep());
        }
        if (r.qtyStep() == null) {
            throw new com.agrostore.inventory.exception.InvalidQuantityException("OFF_STEP",
                    "Unit '" + r.unitName() + "' needs a quantity step because the product is sold by measure");
        }
        return new Rules(r.minSaleQty() != null ? r.minSaleQty() : r.qtyStep(), r.qtyStep());
    }
}
