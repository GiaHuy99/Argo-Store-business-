package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.PackagingUnitResponse;
import com.agrostore.inventory.api.dto.ProductRequest;
import com.agrostore.inventory.api.dto.ProductResponse;
import com.agrostore.inventory.api.dto.StockBreakdownResponse;
import com.agrostore.inventory.domain.StockBreakdownFormatter;
import com.agrostore.inventory.exception.ProductNotFoundException;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.ProductPackagingUnit;
import com.agrostore.inventory.repository.ProductPackagingUnitRepository;
import com.agrostore.inventory.repository.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ProductServiceImpl implements IProductService {

    private final ProductRepository productRepository;
    private final ProductPackagingUnitRepository packagingUnitRepository;

    public ProductServiceImpl(ProductRepository productRepository,
                              ProductPackagingUnitRepository packagingUnitRepository) {
        this.productRepository = productRepository;
        this.packagingUnitRepository = packagingUnitRepository;
    }

    @Transactional
    @Override
    public ProductResponse create(ProductRequest request) {
        Product product = new Product(
                request.name(), request.category(), request.productType(),
                request.baseUnit(), request.saleMode(), request.description());
        Product saved = productRepository.save(product);
        return toResponse(saved, packagingUnitRepository.findByProductIdAndIsActiveTrue(saved.getId()));
    }

    @Transactional(readOnly = true)
    @Override
    public ProductResponse findById(Long id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
        return toResponse(product, packagingUnitRepository.findByProductIdAndIsActiveTrue(id));
    }

    @Transactional(readOnly = true)
    @Override
    public Page<ProductResponse> search(String q, Pageable pageable) {
        Page<Product> page = (q == null || q.isBlank())
                ? productRepository.findAll(pageable)
                : productRepository.searchByNameOrCategory(q, pageable);

        List<Long> ids = page.map(Product::getId).toList();
        Map<Long, List<ProductPackagingUnit>> unitsByProduct = ids.isEmpty()
                ? Map.of()
                : packagingUnitRepository.findByProductIdIn(ids).stream()
                        .collect(Collectors.groupingBy(u -> u.getProduct().getId()));

        return page.map(p -> {
            List<ProductPackagingUnit> units = unitsByProduct.getOrDefault(p.getId(), List.of());
            return ProductResponse.from(p, breakdown(p, units),
                    units.stream().map(PackagingUnitResponse::from).toList());
        });
    }

    @Transactional
    @Override
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
        product.update(request.name(), request.category(), request.productType(),
                request.description(), product.isActive());
        if (request.saleMode() != null) {
            product.changeSaleMode(request.saleMode());
        }
        return toResponse(product, packagingUnitRepository.findByProductIdAndIsActiveTrue(id));
    }

    @Transactional
    @Override
    public void delete(Long id) {
        productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
        productRepository.deleteById(id);
    }

    private static ProductResponse toResponse(Product product, List<ProductPackagingUnit> activeUnits) {
        return ProductResponse.from(product, breakdown(product, activeUnits),
                activeUnits.stream().map(PackagingUnitResponse::from).toList());
    }

    static StockBreakdownResponse breakdown(Product product, List<ProductPackagingUnit> units) {
        return StockBreakdownResponse.from(
                StockBreakdownFormatter.breakdown(InventorySnapshots.of(product, units)));
    }
}
