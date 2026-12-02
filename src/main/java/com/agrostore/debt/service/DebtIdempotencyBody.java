package com.agrostore.debt.service;

import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.debt.api.dto.WriteOffRequest;

/**
 * The exact objects the debt services hash for their {@code Idempotency-Key} records (D14).
 *
 * <p>They live here, shared, because the controller needs the <em>same</em> hash input: when
 * two identical POSTs race, the loser catches the UNIQUE violation and has to look the
 * winner's record up by {@code (key, endpoint, requestHash)}. A hash built from a different
 * shape would miss the record and surface the race as a 500.
 *
 * <p>Several of these bodies carry an id that is not in the JSON body — a reversal body is
 * only {@code {reason}}, so without the payment id two reversals of different receipts with
 * the same reason would collide on one key.
 */
public final class DebtIdempotencyBody {

    private DebtIdempotencyBody() {
    }

    public record Reversal(Long paymentId, String reason) {
    }

    public record WriteOff(Long customerId, WriteOffRequest request) {
    }

    public record OpeningBalance(Long customerId, OpeningBalanceRequest request) {
    }
}
