package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtRefType;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.DebtLedgerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * DEBT-08 (D18). Reduces the sale's debt principal by the refund, capped at what that sale's
 * debt still owes; the excess is cash. Interest is never touched — not read to decide
 * anything, not reduced, not cancelled — so a debt can end at {@code principal_remaining = 0}
 * with interest still owed, stay {@code OPEN}, stop accruing (the accrual base is principal)
 * and be collected like any other interest.
 */
@Service
public class DebtReturnServiceImpl implements IDebtReturnService {

    private static final Logger log = LoggerFactory.getLogger(DebtReturnServiceImpl.class);

    private final IDebtLedgerService ledgerService;
    private final CustomerDebtRepository debtRepository;
    private final DebtLedgerRepository ledgerRepository;

    public DebtReturnServiceImpl(IDebtLedgerService ledgerService,
                                 CustomerDebtRepository debtRepository,
                                 DebtLedgerRepository ledgerRepository) {
        this.ledgerService = ledgerService;
        this.debtRepository = debtRepository;
        this.ledgerRepository = ledgerRepository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ReturnDebtEffect applyReturnCredit(Long saleId, Long returnId, BigDecimal refundAmount,
                                              LocalDateTime occurredAt) {
        BigDecimal refund = Money.of(refundAmount);
        Optional<CustomerDebt> origin = debtRepository.findByOriginSaleId(saleId);
        if (origin.isEmpty()) {
            // A walk-in sale, or a sale paid in full: the whole refund is cash.
            return new ReturnDebtEffect(Money.ZERO, refund, Money.ZERO);
        }

        Long customerId = origin.get().getCustomer().getId();
        // D12: the caller already holds the sale and product locks; the customer comes last.
        Customer customer = ledgerService.lockCustomerForDebtWrite(customerId);
        CustomerDebt debt = reread(customerId, origin.get().getId());

        BigDecimal debtReduced = Money.min(refund, debt.getPrincipalRemaining());
        if (Money.isPositive(debtReduced)) {
            // Principal only. reduceForReturn() does not read or write any interest field,
            // and zero principal does not settle a debt that still owes interest (D18).
            debt.reduceForReturn(debtReduced);
            ledgerService.append(LedgerEntryCommand.returnCredit(customer, debt, debtReduced,
                    returnId, occurredAt, "Trả hàng giảm nợ gốc"));
        }
        BigDecimal cashRefund = Money.of(refund.subtract(debtReduced));
        log.info("return_credit_applied saleId={} returnId={} customerId={} debtReduced={} "
                        + "cashRefund={} interestStillOwed={}", saleId, returnId, customerId,
                debtReduced.toPlainString(), cashRefund.toPlainString(),
                debt.getInterestRemaining().toPlainString());
        return new ReturnDebtEffect(debtReduced, cashRefund, debt.getInterestRemaining());
    }

    @Override
    @Transactional(readOnly = true)
    public ReturnDebtEffect describe(Long returnId, Long saleId, BigDecimal refundAmount) {
        BigDecimal refund = Money.of(refundAmount);
        List<DebtLedgerEntry> entries = ledgerRepository.findByEntryTypeAndRefTypeAndRefId(
                DebtEntryType.RETURN_CREDIT, DebtRefType.RETURN, returnId);
        BigDecimal debtReduced = Money.ZERO;
        for (DebtLedgerEntry entry : entries) {
            debtReduced = Money.of(debtReduced.add(entry.getPrincipalDelta().negate()));
        }
        BigDecimal interestStillOwed = debtRepository.findByOriginSaleId(saleId)
                .map(CustomerDebt::getInterestRemaining)
                .orElse(Money.ZERO);
        return new ReturnDebtEffect(debtReduced, Money.of(refund.subtract(debtReduced)),
                interestStillOwed);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ReturnDebtEffect> describeAll(List<ReturnRef> returns) {
        if (returns == null || returns.isEmpty()) {
            return Map.of();
        }
        // HIGH-4: one query for every RETURN_CREDIT entry of the page…
        List<Long> returnIds = returns.stream().map(ReturnRef::returnId).filter(id -> id != null)
                .distinct().toList();
        Map<Long, BigDecimal> reducedByReturn = new HashMap<>();
        for (DebtLedgerEntry entry : ledgerRepository.findByEntryTypeAndRefTypeAndRefIdIn(
                DebtEntryType.RETURN_CREDIT, DebtRefType.RETURN, returnIds)) {
            reducedByReturn.merge(entry.getRefId(), Money.of(entry.getPrincipalDelta().negate()),
                    (a, b) -> Money.of(a.add(b)));
        }
        // …and one for the debts of every sale on the page.
        List<Long> saleIds = returns.stream().map(ReturnRef::saleId).filter(id -> id != null)
                .distinct().toList();
        Map<Long, BigDecimal> interestBySale = new HashMap<>();
        if (!saleIds.isEmpty()) {
            for (CustomerDebt debt : debtRepository.findByOriginSaleIdIn(saleIds)) {
                interestBySale.put(debt.getOriginSale().getId(), debt.getInterestRemaining());
            }
        }

        Map<Long, ReturnDebtEffect> effects = new LinkedHashMap<>();
        for (ReturnRef ref : returns) {
            BigDecimal refund = Money.of(ref.refundAmount());
            BigDecimal debtReduced = reducedByReturn.getOrDefault(ref.returnId(), Money.ZERO);
            BigDecimal interestStillOwed = interestBySale.getOrDefault(ref.saleId(), Money.ZERO);
            effects.put(ref.returnId(), new ReturnDebtEffect(debtReduced,
                    Money.of(refund.subtract(debtReduced)), interestStillOwed));
        }
        return Map.copyOf(effects);
    }

    /** Locking read: the customer lock was just granted, so read the rows at their latest version. */
    private CustomerDebt reread(Long customerId, Long debtId) {
        return debtRepository.findByCustomerIdForUpdate(customerId).stream()
                .filter(d -> d.getId().equals(debtId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Debt " + debtId + " vanished under the customer lock"));
    }
}
