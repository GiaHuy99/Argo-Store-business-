package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.exception.DebtNotFoundException;
import com.agrostore.debt.exception.InvalidPaymentAmountException;
import com.agrostore.debt.exception.InvalidWaiverException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.IdempotentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/** DEBT-09. One debt row with {@code origin_type = OPENING_BALANCE} plus its ledger entry. */
@Service
public class OpeningBalanceServiceImpl implements IOpeningBalanceService {

    private static final Logger log = LoggerFactory.getLogger(OpeningBalanceServiceImpl.class);

    private final IDebtLedgerService ledgerService;
    private final CustomerDebtRepository debtRepository;
    private final IdempotencyService idempotencyService;

    public OpeningBalanceServiceImpl(IDebtLedgerService ledgerService,
                                     CustomerDebtRepository debtRepository,
                                     IdempotencyService idempotencyService) {
        this.ledgerService = ledgerService;
        this.debtRepository = debtRepository;
        this.idempotencyService = idempotencyService;
    }

    @Override
    @Transactional
    public IdempotentResult<CustomerDebtResponse> create(Long customerId,
                                                         OpeningBalanceRequest request,
                                                         String idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<Long> replay = idempotencyService.begin(idempotencyKey,
                    IdempotentEndpoint.OPENING_BALANCE,
                    idempotencyService.hash(new DebtIdempotencyBody.OpeningBalance(customerId, request)));
            if (replay.isPresent()) {
                return new IdempotentResult<>(findDebt(replay.get()), true);
            }
        }

        BigDecimal amount = Money.of(request.amount());
        if (!Money.isPositive(amount)) {
            throw new InvalidPaymentAmountException("Số nợ đầu kỳ phải lớn hơn 0");
        }
        LocalDate openedOn = request.openedOn();
        // MEDIUM-12: a dueDate before openedOn silently stored grace_days_granted = 0 and a due
        // date already in the past, so the debt began accruing over days nobody intended and
        // FIN-03's "free credit given" lost the discrepancy. Reject it instead.
        if (request.dueDate() != null && request.dueDate().isBefore(openedOn)) {
            throw new InvalidWaiverException(
                    "Ngày đến hạn không được trước ngày ghi nợ (" + openedOn + ")");
        }
        Customer customer = ledgerService.lockCustomerForDebtWrite(customerId);

        // D7: the grace is applied exactly once, here, and the days granted are snapshotted.
        LocalDate dueDate = request.dueDate() != null
                ? request.dueDate()
                : openedOn.plusDays(customer.graceDaysForNewDebt());
        long graceDays = Math.max(0, ChronoUnit.DAYS.between(openedOn, dueDate));

        CustomerDebt debt = debtRepository.save(new CustomerDebt(customer,
                DebtOriginType.OPENING_BALANCE, null, amount, openedOn, dueDate, (int) graceDays));

        // HIGH-1 / D17: a customer holding store credit spends it on this debt immediately, the
        // same way a sale does — otherwise the append would break D6 ("credit can exist only
        // while nothing is owed") and the whole opening balance would answer 500.
        BigDecimal prepaidApplied = Money.min(customer.getDebtPrepaid(), amount);
        if (Money.isPositive(prepaidApplied)) {
            debt.applyPrincipalPayment(prepaidApplied);
        }
        ledgerService.append(LedgerEntryCommand.openingBalance(customer, debt, amount,
                prepaidApplied, openedOn.atStartOfDay(), request.note()));

        log.info("opening_balance_created customerId={} amount={} prepaidApplied={} openedOn={} "
                        + "dueDate={}", customerId, amount.toPlainString(),
                prepaidApplied.toPlainString(), openedOn, dueDate);
        if (idempotencyKey != null) {
            idempotencyService.complete(idempotencyKey, IdempotentEndpoint.OPENING_BALANCE,
                    debt.getId());
        }
        return new IdempotentResult<>(CustomerDebtResponse.from(debt), false);
    }


    @Override
    @Transactional(readOnly = true)
    public CustomerDebtResponse findById(Long debtId) {
        return findDebt(debtId);
    }

    private CustomerDebtResponse findDebt(Long debtId) {
        return debtRepository.findById(debtId)
                .map(CustomerDebtResponse::from)
                .orElseThrow(() -> new DebtNotFoundException(debtId));
    }
}
