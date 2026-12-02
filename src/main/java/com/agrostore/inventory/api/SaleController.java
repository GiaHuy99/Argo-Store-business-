package com.agrostore.inventory.api;

import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.SalePreviewResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.ISaleService;
import com.agrostore.system.api.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/sales")
@Validated
@PreAuthorize("isAuthenticated()")
public class SaleController {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final ISaleService saleService;
    private final IdempotencyService idempotencyService;

    public SaleController(ISaleService saleService, IdempotencyService idempotencyService) {
        this.saleService = saleService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping
    public ResponseEntity<SaleTransactionResponse> create(
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateSaleRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.SALE, key, request,
                () -> saleService.create(request, key), saleService::findById);
    }

    @PostMapping("/preview")
    public ResponseEntity<SalePreviewResponse> preview(@Valid @RequestBody CreateSaleRequest request) {
        return ResponseEntity.ok(saleService.preview(request));
    }

    @GetMapping
    public ResponseEntity<PageResponse<SaleTransactionResponse>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") @Max(200) int size,
            @RequestParam(required = false) Long customerId,
            @RequestParam(defaultValue = "false") boolean unpaidOnly) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return ResponseEntity.ok(PageResponse.from(saleService.search(customerId, unpaidOnly, pageable)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<SaleTransactionResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(saleService.findById(id));
    }
}
