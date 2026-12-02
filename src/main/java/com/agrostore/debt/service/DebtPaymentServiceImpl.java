package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.api.dto.CreatePaymentRequest;
import com.agrostore.debt.config.DebtLimitsProperties;
import com.agrostore.debt.api.dto.DebtPaymentResponse;
import com.agrostore.debt.api.dto.ReversePaymentRequest;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.domain.PaymentAllocator;
import com.agrostore.debt.domain.PaymentAllocator.Allocation;
import com.agrostore.debt.domain.PaymentAllocator.AllocationResult;
import com.agrostore.debt.exception.CannotReverseReversalException;
import com.agrostore.debt.exception.InvalidPaymentAmountException;
import com.agrostore.debt.exception.PaymentAlreadyReversedException;
import com.agrostore.debt.exception.PaymentNotFoundException;
import com.agrostore.debt.exception.PrepaidAlreadyConsumedException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtPayment;
import com.agrostore.debt.persistence.DebtPaymentAllocation;
import com.agrostore.debt.persistence.PaymentMethod;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.DebtPaymentAllocationRepository;
import com.agrostore.debt.repository.DebtPaymentRepository;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.IdempotentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * DEBT-03 payments and DEBT-07 reversals. The sequence is always the same: lock the customer
 * (D12), read {@code customer_debts} under that lock (never the caches, D5), let the pure
 * {@link PaymentAllocator} decide (D10), then write the receipt, the allocation rows, the
 * per-debt updates and <b>one</b> ledger entry through {@link IDebtLedgerService} (D2, D4).
 */
@Service
public class DebtPaymentServiceImpl implements IDebtPaymentService {

    private static final Logger log = LoggerFactory.getLogger(DebtPaymentServiceImpl.class);
    private static final String REF_PREFIX = "PAY-";
    /**
     * MEDIUM-8: 8 hex characters of a UUID behind a UNIQUE constraint is a 2^32 space, which
     * by the birthday bound reaches ~1 % collision probability at ~10 000 receipts — and a
     * collision surfaces as an unrecognised DataIntegrityViolationException, i.e. a 500 with a
     * rolled-back payment. Scoping the random part to the day makes a collision require two
     * receipts of the same day drawing the same 2^32 value.
     */
    private static final DateTimeFormatter REF_DAY = DateTimeFormatter.ofPattern("yyMMdd");

    private final IDebtLedgerService ledgerService;
    private final CustomerDebtRepository debtRepository;
    private final DebtPaymentRepository paymentRepository;
    private final DebtPaymentAllocationRepository allocationRepository;
    private final PaymentAllocator allocator;
    private final IdempotencyService idempotencyService;
    private final DebtLimitsProperties limits;
    private final CurrentActor currentActor;
    private final Clock clock;

    public DebtPaymentServiceImpl(IDebtLedgerService ledgerService,
                                  CustomerDebtRepository debtRepository,
                                  DebtPaymentRepository paymentRepository,
                                  DebtPaymentAllocationRepository allocationRepository,
                                  PaymentAllocator allocator,
                                  IdempotencyService idempotencyService,
                                  DebtLimitsProperties limits,
                                  CurrentActor currentActor,
                                  Clock clock) {
        this.ledgerService = ledgerService;
        this.debtRepository = debtRepository;
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.allocator = allocator;
        this.idempotencyService = idempotencyService;
        this.limits = limits;
        this.currentActor = currentActor;
        this.clock = clock;
    }

    // ── DEBT-03: record a payment ──────────────────────────────────────────────

    @Override
    @Transactional
    public IdempotentResult<DebtPaymentResponse> record(CreatePaymentRequest request,
                                                        String idempotencyKey) {
        Optional<Long> replay = begin(idempotencyKey, IdempotentEndpoint.DEBT_PAYMENT, request);
        if (replay.isPresent()) {
            return new IdempotentResult<>(findById(replay.get()), true);
        }

        BigDecimal amount = Money.of(request.amount());
        if (!Money.isPositive(amount)) {
            throw new InvalidPaymentAmountException("Số tiền trả phải lớn hơn 0");
        }
        // HIGH-S5: @Digits stops an overflow, not an absurdity. One receipt may not exceed the
        // shop's configured ceiling, because a surplus becomes spendable store credit (D17).
        if (amount.compareTo(limits.maxPaymentAmount()) > 0) {
            throw new InvalidPaymentAmountException("Số tiền một phiếu thu không được vượt "
                    + limits.maxPaymentAmount().toPlainString());
        }
        Customer customer = ledgerService.lockCustomerForDebtWrite(request.customerId());
        // Locking read: the customer lock has just been granted, so the rows must be read at
        // their latest committed version, not from this transaction's earlier snapshot.
        List<CustomerDebt> fifo = debtRepository.findOpenFifoForUpdate(customer.getId());

        // Throws PaymentExceedsDebtException (400) when there is a surplus and the operator
        // has not confirmed it with allowPrepayment (D10).
        AllocationResult allocated = allocator.allocate(fifo, amount, request.allowsPrepayment());

        // HIGH-S5: and the credit it would leave behind may not exceed the ceiling either —
        // the surplus of several legal receipts must not add up to an unbounded balance.
        BigDecimal creditAfter = Money.of(customer.getDebtPrepaid().add(allocated.prepaid()));
        if (creditAfter.compareTo(limits.maxStoreCredit()) > 0) {
            throw new InvalidPaymentAmountException("Tiền dư của khách sẽ là "
                    + creditAfter.toPlainString() + ", vượt mức tối đa "
                    + limits.maxStoreCredit().toPlainString());
        }

        LocalDate paidOn = request.paidOn() == null ? LocalDate.now(clock) : request.paidOn();
        PaymentMethod method = request.method() == null ? PaymentMethod.CASH : request.method();
        DebtPayment payment = paymentRepository.saveAndFlush(new DebtPayment(newRef(), customer,
                amount, allocated.interestPaid(), allocated.principalPaid(), allocated.prepaid(),
                method, paidOn, request.note(), currentActor.name()));

        Map<Long, CustomerDebt> byId = indexById(fifo);
        for (Allocation allocation : allocated.allocations()) {
            CustomerDebt debt = byId.get(allocation.debtId());
            debt.applyInterestPayment(allocation.interestPaid());
            debt.applyPrincipalPayment(allocation.principalPaid());
            DebtPaymentAllocation row = allocationRepository.save(new DebtPaymentAllocation(
                    payment, debt, allocation.interestPaid(), allocation.principalPaid()));
            payment.addAllocation(row);
        }

        ledgerService.append(LedgerEntryCommand.payment(customer, allocated.principalPaid(),
                allocated.interestPaid(), allocated.prepaid(), payment.getId(),
                occurredAt(paidOn), request.note()));

        log.info("debt_payment_recorded ref={} customerId={} amount={} interest={} principal={} "
                        + "prepaid={} actor={}",
                payment.getPaymentRef(), customer.getId(), amount.toPlainString(),
                allocated.interestPaid().toPlainString(), allocated.principalPaid().toPlainString(),
                allocated.prepaid().toPlainString(), payment.getCreatedBy());
        complete(idempotencyKey, IdempotentEndpoint.DEBT_PAYMENT, payment.getId());
        return new IdempotentResult<>(DebtPaymentResponse.from(payment), false);
    }

    // ── DEBT-07: reverse a payment ─────────────────────────────────────────────

    @Override
    @Transactional
    public IdempotentResult<DebtPaymentResponse> reverse(Long paymentId,
                                                         ReversePaymentRequest request,
                                                         String idempotencyKey) {
        Optional<Long> replay = begin(idempotencyKey, IdempotentEndpoint.PAYMENT_REVERSAL,
                new DebtIdempotencyBody.Reversal(paymentId, request.reason()));
        if (replay.isPresent()) {
            return new IdempotentResult<>(findById(replay.get()), true);
        }

        // D12: the customer row is locked before the payment is read, so two concurrent
        // reversals of the same receipt are serialised and the second one sees reversed_by_id.
        Long customerId = paymentRepository.findCustomerIdById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
        Customer customer = ledgerService.lockCustomerForDebtWrite(customerId);
        DebtPayment original = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
        if (original.isReversal()) {
            throw new CannotReverseReversalException(original.getPaymentRef());
        }
        if (original.isReversed()) {
            throw new PaymentAlreadyReversedException(original.getPaymentRef());
        }
        BigDecimal prepaidToRemove = Money.of(original.getPrepaidAmount());
        if (Money.isPositive(prepaidToRemove)
                && customer.getDebtPrepaid().compareTo(prepaidToRemove) < 0) {
            throw new PrepaidAlreadyConsumedException(original.getPaymentRef(), prepaidToRemove,
                    customer.getDebtPrepaid());
        }

        LocalDate paidOn = LocalDate.now(clock);
        DebtPayment reversal = paymentRepository.saveAndFlush(
                DebtPayment.reversalOf(newRef(), original, paidOn, request.reason(),
                        currentActor.name()));

        // Locking read first, so the replay below works on the current rows (see record()).
        debtRepository.findByCustomerIdForUpdate(customerId);

        // D11: replay the stored allocations exactly — never recompute them.
        BigDecimal interestRestored = Money.ZERO;
        BigDecimal principalRestored = Money.ZERO;
        for (DebtPaymentAllocation stored : allocationRepository
                .findByPaymentIdOrderByIdAsc(original.getId())) {
            CustomerDebt debt = stored.getDebt();
            // restore() re-opens a SETTLED debt and deliberately leaves last_accrual_date alone.
            debt.restore(stored.getInterestPaid(), stored.getPrincipalPaid());
            DebtPaymentAllocation mirror = allocationRepository.save(new DebtPaymentAllocation(
                    reversal, debt, stored.getInterestPaid(), stored.getPrincipalPaid()));
            reversal.addAllocation(mirror);
            interestRestored = Money.of(interestRestored.add(stored.getInterestPaid()));
            principalRestored = Money.of(principalRestored.add(stored.getPrincipalPaid()));
        }
        original.markReversedBy(reversal);

        // HIGH-1 / D17: the customer may still hold credit this receipt did not create (the
        // surplus of another payment). Leaving it untouched while the debt comes back would
        // break D6 and the reversal would die on DEBT_LEDGER_INVARIANT, so the leftover credit
        // is spent on the restored debt here, in the same transaction and under the same lock —
        // exactly what a sale does with store credit.
        BigDecimal leftoverCredit = Money.of(customer.getDebtPrepaid().subtract(prepaidToRemove));
        AllocationResult fromCredit = spendCredit(customerId, leftoverCredit);

        ledgerService.append(LedgerEntryCommand.paymentReversal(customer, principalRestored,
                interestRestored, prepaidToRemove, fromCredit.principalPaid(),
                fromCredit.interestPaid(), reversal.getId(), occurredAt(paidOn),
                "Huỷ phiếu thu " + original.getPaymentRef() + ": " + request.reason()));

        log.info("debt_payment_reversed ref={} reverses={} customerId={} interest={} principal={} "
                        + "prepaid={} creditReapplied={} actor={}",
                reversal.getPaymentRef(), original.getPaymentRef(), customerId,
                interestRestored.toPlainString(), principalRestored.toPlainString(),
                prepaidToRemove.toPlainString(),
                Money.of(fromCredit.interestPaid().add(fromCredit.principalPaid())).toPlainString(),
                reversal.getCreatedBy());
        complete(idempotencyKey, IdempotentEndpoint.PAYMENT_REVERSAL, reversal.getId());
        return new IdempotentResult<>(DebtPaymentResponse.from(reversal), false);
    }

    // ── Queries ────────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public DebtPaymentResponse findById(Long id) {
        return paymentRepository.findById(id)
                .map(DebtPaymentResponse::from)
                .orElseThrow(() -> new PaymentNotFoundException(id));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DebtPaymentResponse> search(Long customerId, LocalDate from, LocalDate to,
                                            Pageable pageable) {
        return paymentRepository.search(customerId, from, to, pageable)
                .map(DebtPaymentResponse::from);
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private Optional<Long> begin(String idempotencyKey, IdempotentEndpoint endpoint, Object body) {
        if (idempotencyKey == null) {
            return Optional.empty();
        }
        return idempotencyService.begin(idempotencyKey, endpoint, idempotencyService.hash(body));
    }

    private void complete(String idempotencyKey, IdempotentEndpoint endpoint, Long resourceId) {
        if (idempotencyKey != null) {
            idempotencyService.complete(idempotencyKey, endpoint, resourceId);
        }
    }

    /**
     * HIGH-1: applies the customer's remaining store credit to their open debts, interest pass
     * then principal pass in FIFO order (D10), and returns what it paid. The caller folds that
     * into the one ledger entry it writes, so there is no intermediate state in which the
     * customer both holds credit and owes money (D6).
     */
    private AllocationResult spendCredit(Long customerId, BigDecimal credit) {
        AllocationResult nothing = new AllocationResult(List.of(), Money.ZERO, Money.ZERO,
                Money.ZERO);
        if (!Money.isPositive(credit)) {
            return nothing;
        }
        // Locking read, after the restore above: these are the rows the credit must pay.
        List<CustomerDebt> fifo = debtRepository.findOpenFifoForUpdate(customerId);
        BigDecimal owed = Money.ZERO;
        for (CustomerDebt debt : fifo) {
            owed = Money.of(owed.add(debt.outstanding()));
        }
        if (!Money.isPositive(owed)) {
            return nothing;
        }
        // allowPrepayment = true: whatever the debts cannot absorb simply stays as credit.
        AllocationResult applied = allocator.allocate(fifo, credit, true);
        Map<Long, CustomerDebt> byId = indexById(fifo);
        for (Allocation allocation : applied.allocations()) {
            CustomerDebt debt = byId.get(allocation.debtId());
            debt.applyInterestPayment(allocation.interestPaid());
            debt.applyPrincipalPayment(allocation.principalPaid());
        }
        return applied;
    }

    private String newRef() {
        return REF_PREFIX + LocalDate.now(clock).format(REF_DAY) + "-"
                + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    /** A receipt dated today happened now; a back-dated one happened at the start of its day. */
    private LocalDateTime occurredAt(LocalDate paidOn) {
        LocalDateTime now = LocalDateTime.now(clock);
        return paidOn.isEqual(now.toLocalDate()) ? now : paidOn.atStartOfDay();
    }

    private static Map<Long, CustomerDebt> indexById(List<CustomerDebt> debts) {
        Map<Long, CustomerDebt> byId = new LinkedHashMap<>();
        debts.forEach(d -> byId.put(d.getId(), d));
        return byId;
    }
}
