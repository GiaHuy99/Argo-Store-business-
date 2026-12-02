package com.agrostore.inventory.api;

import com.agrostore.inventory.api.dto.PackagingUnitRequest;
import com.agrostore.inventory.api.dto.PackagingUnitResponse;
import com.agrostore.inventory.api.dto.ProductRequest;
import com.agrostore.inventory.api.dto.ProductResponse;
import com.agrostore.inventory.service.IPackagingUnitService;
import com.agrostore.inventory.service.IProductService;
import com.agrostore.system.api.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@PreAuthorize("isAuthenticated()")
public class ProductController {

    private final IProductService productService;
    private final IPackagingUnitService packagingUnitService;

    public ProductController(IProductService productService,
                             IPackagingUnitService packagingUnitService) {
        this.productService = productService;
        this.packagingUnitService = packagingUnitService;
    }

    // ── Products ───────────────────────────────────────────────────────────────

    @GetMapping("/api/v1/products")
    public ResponseEntity<PageResponse<ProductResponse>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") @Max(200) int size,
            @RequestParam(defaultValue = "") @Size(max = 200) String search) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return ResponseEntity.ok(PageResponse.from(productService.search(search, pageable)));
    }

    @PostMapping("/api/v1/products")
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(productService.create(request));
    }

    @GetMapping("/api/v1/products/{id}")
    public ResponseEntity<ProductResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(productService.findById(id));
    }

    @PutMapping("/api/v1/products/{id}")
    public ResponseEntity<ProductResponse> update(@PathVariable Long id,
                                                   @Valid @RequestBody ProductRequest request) {
        return ResponseEntity.ok(productService.update(id, request));
    }

    @DeleteMapping("/api/v1/products/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        productService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // ── Packaging Units ────────────────────────────────────────────────────────

    @GetMapping("/api/v1/products/{productId}/units")
    public ResponseEntity<List<PackagingUnitResponse>> listUnits(@PathVariable Long productId) {
        return ResponseEntity.ok(packagingUnitService.findByProduct(productId));
    }

    @PostMapping("/api/v1/products/{productId}/units")
    public ResponseEntity<PackagingUnitResponse> createUnit(
            @PathVariable Long productId,
            @Valid @RequestBody PackagingUnitRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(packagingUnitService.create(productId, request));
    }

    @PutMapping("/api/v1/products/{productId}/units/{unitId}")
    public ResponseEntity<PackagingUnitResponse> updateUnit(
            @PathVariable Long productId,
            @PathVariable Long unitId,
            @Valid @RequestBody PackagingUnitRequest request) {
        return ResponseEntity.ok(packagingUnitService.update(productId, unitId, request));
    }

    @DeleteMapping("/api/v1/products/{productId}/units/{unitId}")
    public ResponseEntity<Void> deleteUnit(@PathVariable Long productId,
                                            @PathVariable Long unitId) {
        packagingUnitService.delete(productId, unitId);
        return ResponseEntity.noContent().build();
    }
}
