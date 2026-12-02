package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.SalePreviewResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface ISaleService {

    /** Internal callers (seeding) — no idempotency. */
    default SaleTransactionResponse create(CreateSaleRequest request) {
        return create(request, null).body();
    }

    /** @param idempotencyKey null = no idempotency (internal use); controllers always pass one. */
    IdempotentResult<SaleTransactionResponse> create(CreateSaleRequest request, String idempotencyKey);

    /** Same allocation and pricing as {@link #create}, no writes, issues instead of 409 (D10). */
    SalePreviewResponse preview(CreateSaleRequest request);

    /** DEBT-01: optional {@code customerId} / {@code unpaidOnly} filters (contracts §F). */
    Page<SaleTransactionResponse> search(Long customerId, boolean unpaidOnly, Pageable pageable);

    default Page<SaleTransactionResponse> search(Pageable pageable) {
        return search(null, false, pageable);
    }

    SaleTransactionResponse findById(Long id);
}
