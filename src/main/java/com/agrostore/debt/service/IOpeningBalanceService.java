package com.agrostore.debt.service;

import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.inventory.service.IdempotentResult;

/**
 * DEBT-09: debt that already existed before the shop started using the system. The debt is
 * dated with the original date the operator entered, so its interest clock starts there —
 * not today.
 */
public interface IOpeningBalanceService {

    /** @param idempotencyKey {@code null} = internal caller (seeding); controllers always pass one (D14). */
    IdempotentResult<CustomerDebtResponse> create(Long customerId, OpeningBalanceRequest request,
                                                  String idempotencyKey);

    /** One debt row by id — what the controller replays after a lost idempotency race. */
    CustomerDebtResponse findById(Long debtId);
}
