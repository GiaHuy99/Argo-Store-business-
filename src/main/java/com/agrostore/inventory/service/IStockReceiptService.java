package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.ReceiptTotals;
import com.agrostore.inventory.api.dto.StockReceiptRequest;
import com.agrostore.inventory.api.dto.StockReceiptResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

public interface IStockReceiptService {

    /** Internal callers (seeding) — no idempotency. */
    default StockReceiptResponse create(StockReceiptRequest request) {
        return create(request, null).body();
    }

    /** @param idempotencyKey null = no idempotency (internal use); controllers always pass one. */
    IdempotentResult<StockReceiptResponse> create(StockReceiptRequest request, String idempotencyKey);

    StockReceiptResponse findById(Long id);

    default Page<StockReceiptResponse> search(Long productId, Pageable pageable) {
        return search(productId, null, null, pageable);
    }

    Page<StockReceiptResponse> search(Long productId, LocalDate from, LocalDate to, Pageable pageable);

    ReceiptTotals totals(Long productId, LocalDate from, LocalDate to);
}
