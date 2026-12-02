package com.agrostore.inventory.api;

import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.IReturnService;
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
@RequestMapping("/api/v1/returns")
@Validated
@PreAuthorize("isAuthenticated()")
public class ReturnController {

    private final IReturnService returnService;
    private final IdempotencyService idempotencyService;

    public ReturnController(IReturnService returnService, IdempotencyService idempotencyService) {
        this.returnService = returnService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping
    public ResponseEntity<SaleReturnResponse> create(
            @RequestHeader(value = SaleController.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateReturnRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.RETURN, key, request,
                () -> returnService.create(request, key), returnService::findById);
    }

    @GetMapping
    public ResponseEntity<PageResponse<SaleReturnResponse>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") @Max(200) int size,
            @RequestParam(required = false) Long saleId) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("returnedAt").descending());
        return ResponseEntity.ok(PageResponse.from(returnService.search(saleId, pageable)));
    }
}
