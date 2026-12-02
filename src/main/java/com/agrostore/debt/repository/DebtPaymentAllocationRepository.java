package com.agrostore.debt.repository;

import com.agrostore.debt.persistence.DebtPaymentAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DebtPaymentAllocationRepository extends JpaRepository<DebtPaymentAllocation, Long> {

    /** The stored record a reversal replays, never recomputes (D11). */
    List<DebtPaymentAllocation> findByPaymentIdOrderByIdAsc(Long paymentId);

    List<DebtPaymentAllocation> findByDebtIdOrderByIdAsc(Long debtId);
}
