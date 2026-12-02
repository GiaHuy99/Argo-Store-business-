package com.agrostore.debt.api;

import com.agrostore.debt.api.dto.CreatePaymentRequest;
import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.debt.service.DebtIdempotencyBody;
import com.agrostore.debt.service.IDebtPaymentService;
import com.agrostore.inventory.api.IdempotentPost;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.system.api.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * DEBT-03 receipts and DEBT-07 reversals — contracts §F, {@code /api/v1/debt-payments}.
 * Both POSTs require an {@code Idempotency-Key} (D14) and go through
 * {@link IdempotentPost}, so a lost race on the UNIQUE index is answered with the winner's
 * receipt instead of a 500.
 */
@RestController
@RequestMapping("/api/v1/debt-payments")
@Validated
@PreAuthorize("isAuthenticated()")
public class DebtPaymentController {

    private final IDebtPaymentService paymentService;
    private final IdempotencyService idempotencyService;

    public DebtPaymentController(IDebtPaymentService paymentService,
                                 IdempotencyService idempotencyService) {
        this.paymentService = paymentService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping
    public ResponseEntity<DebtPaymentResponse> create(
            @RequestHeader(value = DebtIdempotency.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.DEBT_PAYMENT, key,
                request, () -> paymentService.record(request, key), paymentService::findById);
    }

    /** DEBT-07. CRITICAL-S1: un-doing a genuine receipt is owner or manager, not every clerk. */
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    @PostMapping("/{id}/reverse")
    public ResponseEntity<DebtPaymentResponse> reverse(
            @PathVariable Long id,
            @RequestHeader(value = DebtIdempotency.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ReversePaymentRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.PAYMENT_REVERSAL, key,
                new DebtIdempotencyBody.Reversal(id, request.reason()),
                () -> paymentService.reverse(id, request, key),
                paymentService::findById);
    }

    @GetMapping
    public ResponseEntity<PageResponse<DebtPaymentResponse>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(200) int size,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        PageRequest pageable = PageRequest.of(page, size,
                Sort.by("paidOn").descending().and(Sort.by("id").descending()));
        return ResponseEntity.ok(PageResponse.from(
                paymentService.search(customerId, from, to, pageable)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DebtPaymentResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(paymentService.findById(id));
    }
}
