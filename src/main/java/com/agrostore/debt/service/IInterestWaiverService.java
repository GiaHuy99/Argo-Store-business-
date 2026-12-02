package com.agrostore.debt.service;

import com.agrostore.debt.api.dto.CreateInterestWaiverRequest;
import com.agrostore.debt.api.dto.InterestWaiverResponse;
import com.agrostore.debt.api.dto.RevokeWaiverRequest;
import com.agrostore.inventory.service.IdempotentResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

/**
 * DEBT-13 interest waivers (D19): a date-range table, never a flag and never an edit of
 * history. Forward-looking days are simply skipped by the accrual job; a backdated window
 * does not rewrite the ledger — the interest already charged inside it is neutralised by a
 * {@code WRITE_OFF} in the same request. Revoking is forward-only.
 */
public interface IInterestWaiverService {

    /** @param idempotencyKey {@code null} = internal caller; controllers always pass one (D14). */
    IdempotentResult<InterestWaiverResponse> create(CreateInterestWaiverRequest request,
                                                    String idempotencyKey);

    /** Forward-only: days before the revocation stay waived, days from it accrue again. */
    InterestWaiverResponse revoke(Long waiverId, RevokeWaiverRequest request);

    InterestWaiverResponse findById(Long waiverId);

    Page<InterestWaiverResponse> search(Long customerId, LocalDate activeOn, Pageable pageable);
}
