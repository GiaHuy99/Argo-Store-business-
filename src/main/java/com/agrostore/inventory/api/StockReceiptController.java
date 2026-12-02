package com.agrostore.inventory.api;

import com.agrostore.inventory.api.dto.StockReceiptPageResponse;
import com.agrostore.inventory.api.dto.StockReceiptRequest;
import com.agrostore.inventory.api.dto.StockReceiptResponse;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IStockReceiptService;
import com.agrostore.inventory.service.IdempotencyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/stock-receipts")
@Validated
@PreAuthorize("isAuthenticated()")
public class StockReceiptController {

    private final IStockReceiptService stockReceiptService;
    private final IdempotencyService idempotencyService;

    public StockReceiptController(IStockReceiptService stockReceiptService, IdempotencyService idempotencyService) {
        this.stockReceiptService = stockReceiptService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping
    public ResponseEntity<StockReceiptResponse> create(
            @RequestHeader(value = SaleController.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody StockReceiptRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.STOCK_RECEIPT, key, request,
                () -> stockReceiptService.create(request, key), stockReceiptService::findById);
    }

    @GetMapping
    public ResponseEntity<StockReceiptPageResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") @Max(200) int size,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("receivedAt").descending());
        return ResponseEntity.ok(StockReceiptPageResponse.from(
                stockReceiptService.search(productId, from, to, pageable),
                stockReceiptService.totals(productId, from, to)));
    }
}
