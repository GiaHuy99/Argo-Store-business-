package com.agrostore.debt.service;

import com.agrostore.debt.api.dto.CreatePaymentRequest;
import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.inventory.service.IdempotentResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

/**
 * DEBT-03 and DEBT-07. Every write locks the customer row PESSIMISTIC_WRITE first (D12),
 * allocates interest-then-principal in FIFO order (D10) and leaves exactly one
 * {@code PAYMENT} / {@code PAYMENT_REVERSAL} ledger entry behind.
 */
public interface IDebtPaymentService {

    /** @param idempotencyKey {@code null} = internal caller (seeding); controllers always pass one (D14). */
    IdempotentResult<DebtPaymentResponse> record(CreatePaymentRequest request, String idempotencyKey);

    /**
     * DEBT-07: replays the stored allocations exactly, never recomputes them. Does not rewind
     * {@code last_accrual_date} (D11). A reversal cannot be reversed, a payment cannot be
     * reversed twice, and a payment whose surplus has been spent cannot be reversed at all.
     */
    IdempotentResult<DebtPaymentResponse> reverse(Long paymentId, ReversePaymentRequest request,
                                                  String idempotencyKey);

    DebtPaymentResponse findById(Long id);

    Page<DebtPaymentResponse> search(Long customerId, LocalDate from, LocalDate to, Pageable pageable);
}
