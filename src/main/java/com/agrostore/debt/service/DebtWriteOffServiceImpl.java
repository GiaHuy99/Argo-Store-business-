package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.api.dto.DebtWriteOffResponse;
import com.agrostore.debt.api.dto.WriteOffRequest;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.exception.DebtNotFoundException;
import com.agrostore.debt.exception.DebtReasonRequiredException;
import com.agrostore.debt.exception.InvalidPaymentAmountException;
import com.agrostore.debt.exception.WriteOffExceedsRemainderException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.WriteOffTarget;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.DebtLedgerRepository;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.IdempotentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * DEBT-12 write-off. The target (interest or principal) is recorded by <b>which delta the
 * entry moves</b>: a write-off touches {@code interest_delta} or {@code principal_delta},
 * never both, so FIN-03 reports forgiven interest and forgiven principal separately by
 * summing those two columns of the {@code WRITE_OFF} rows. No extra column, no change to
 * {@code V13}.
 */
@Service
public class DebtWriteOffServiceImpl implements IDebtWriteOffService {

    private static final Logger log = LoggerFactory.getLogger(DebtWriteOffServiceImpl.class);

    private final IDebtLedgerService ledgerService;
    private final CustomerDebtRepository debtRepository;
    private final DebtLedgerRepository ledgerRepository;
    private final IdempotencyService idempotencyService;
    private final Clock clock;

    public DebtWriteOffServiceImpl(IDebtLedgerService ledgerService,
                                   CustomerDebtRepository debtRepository,
                                   DebtLedgerRepository ledgerRepository,
                                   IdempotencyService idempotencyService,
                                   Clock clock) {
        this.ledgerService = ledgerService;
        this.debtRepository = debtRepository;
        this.ledgerRepository = ledgerRepository;
        this.idempotencyService = idempotencyService;
        this.clock = clock;
    }

    @Override
    @Transactional
    public IdempotentResult<DebtWriteOffResponse> writeOff(Long customerId, WriteOffRequest request,
                                                           String idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<Long> replay = idempotencyService.begin(idempotencyKey,
                    IdempotentEndpoint.DEBT_WRITE_OFF,
                    idempotencyService.hash(new DebtIdempotencyBody.WriteOff(customerId, request)));
            if (replay.isPresent()) {
                return new IdempotentResult<>(findEntry(replay.get()), true);
            }
        }

        // The reason is mandatory even for internal callers: bean validation guards the HTTP
        // boundary, this guards everything else (DEBT-12).
        if (request.reason() == null || request.reason().isBlank()) {
            throw new DebtReasonRequiredException("Xoá nợ phải có lý do");
        }
        BigDecimal amount = Money.of(request.amount());
        if (!Money.isPositive(amount)) {
            throw new InvalidPaymentAmountException("Số tiền xoá nợ phải lớn hơn 0");
        }

        Customer customer = ledgerService.lockCustomerForDebtWrite(customerId);
        CustomerDebt debt = debtOf(customerId, request.debtId());
        LocalDateTime occurredAt = LocalDateTime.now(clock);

        DebtLedgerEntry entry = request.target() == WriteOffTarget.INTEREST
                ? forgiveInterest(customer, debt, amount, request.reason(), occurredAt)
                : forgivePrincipal(customer, debt, amount, request.reason(), occurredAt);

        log.info("debt_write_off customerId={} debtId={} target={} amount={}",
                customerId, debt.getId(), request.target(), amount.toPlainString());
        if (idempotencyKey != null) {
            idempotencyService.complete(idempotencyKey, IdempotentEndpoint.DEBT_WRITE_OFF,
                    entry.getId());
        }
        return new IdempotentResult<>(DebtWriteOffResponse.from(entry), false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public DebtLedgerEntry forgiveInterest(Customer lockedCustomer, CustomerDebt debt,
                                           BigDecimal amount, String reason,
                                           LocalDateTime occurredAt) {
        BigDecimal forgiven = Money.of(amount);
        if (forgiven.compareTo(debt.getInterestRemaining()) > 0) {
            throw new WriteOffExceedsRemainderException(WriteOffTarget.INTEREST, forgiven,
                    debt.getInterestRemaining());
        }
        debt.forgiveInterest(forgiven);
        return ledgerService.append(LedgerEntryCommand.writeOff(lockedCustomer, debt,
                Money.ZERO, forgiven, occurredAt, reason));
    }

    private DebtLedgerEntry forgivePrincipal(Customer lockedCustomer, CustomerDebt debt,
                                             BigDecimal amount, String reason,
                                             LocalDateTime occurredAt) {
        BigDecimal forgiven = Money.of(amount);
        if (forgiven.compareTo(debt.getPrincipalRemaining()) > 0) {
            throw new WriteOffExceedsRemainderException(WriteOffTarget.PRINCIPAL, forgiven,
                    debt.getPrincipalRemaining());
        }
        debt.forgivePrincipal(forgiven);
        return ledgerService.append(LedgerEntryCommand.writeOff(lockedCustomer, debt,
                forgiven, Money.ZERO, occurredAt, reason));
    }

    /** A locking read of the customer's debts, then the one asked for — never a bare findById. */
    private CustomerDebt debtOf(Long customerId, Long debtId) {
        return debtRepository.findByCustomerIdForUpdate(customerId).stream()
                .filter(d -> d.getId().equals(debtId))
                .findFirst()
                .orElseThrow(() -> new DebtNotFoundException(debtId));
    }

    @Override
    @Transactional(readOnly = true)
    public DebtWriteOffResponse findByLedgerEntryId(Long ledgerEntryId) {
        return findEntry(ledgerEntryId);
    }

    private DebtWriteOffResponse findEntry(Long entryId) {
        return ledgerRepository.findById(entryId)
                .map(DebtWriteOffResponse::from)
                .orElseThrow(() -> new DebtNotFoundException(entryId));
    }

}
