package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface IReturnService {

    /** Internal callers (seeding) — no idempotency. */
    default SaleReturnResponse create(CreateReturnRequest request) {
        return create(request, null).body();
    }

    /** @param idempotencyKey null = no idempotency (internal use); controllers always pass one. */
    IdempotentResult<SaleReturnResponse> create(CreateReturnRequest request, String idempotencyKey);

    SaleReturnResponse findById(Long id);

    Page<SaleReturnResponse> search(Long saleId, Pageable pageable);
}
