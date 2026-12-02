package com.agrostore.debt.service;

import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.debt.api.dto.CreateInterestWaiverRequest;
import com.agrostore.debt.api.dto.InterestWaiverResponse;
import com.agrostore.debt.api.dto.RevokeWaiverRequest;
import com.agrostore.debt.config.DebtLimitsProperties;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.exception.DebtNotFoundException;
import com.agrostore.debt.exception.DebtReasonRequiredException;
import com.agrostore.debt.exception.InvalidWaiverException;
import com.agrostore.debt.exception.WaiverAlreadyRevokedException;
import com.agrostore.debt.exception.WaiverConfirmationRequiredException;
import com.agrostore.debt.exception.WaiverNotFoundException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.InterestWaiver;
import com.agrostore.debt.persistence.WaiverScope;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.DebtLedgerRepository;
import com.agrostore.debt.repository.InterestWaiverRepository;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.IdempotentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DEBT-13 interest waivers (D19).
 *
 * <p>A waiver is a row in a date-range table. Nothing about the past is edited: the accrual
 * job skips the waived days it has not reached yet (and adds what it skipped to
 * {@code interest_forgone}), and when the window reaches back over days that were already
 * charged, this service writes a {@code WRITE_OFF} (target = interest, the waiver's reason)
 * for exactly that amount — the {@code INTEREST_ACCRUED} entries stay exactly as they were
 * (D4). Revoking sets {@code revoked_on}; days before it stay waived.
 */
@Service
public class InterestWaiverServiceImpl implements IInterestWaiverService {

    private static final Logger log = LoggerFactory.getLogger(InterestWaiverServiceImpl.class);

    private final IDebtLedgerService ledgerService;
    private final IDebtWriteOffService writeOffService;
    private final InterestWaiverRepository waiverRepository;
    private final CustomerDebtRepository debtRepository;
    private final DebtLedgerRepository ledgerRepository;
    private final CustomerRepository customerRepository;
    private final IdempotencyService idempotencyService;
    private final DebtLimitsProperties limits;
    private final CurrentActor currentActor;
    private final Clock clock;

    /** HIGH-S3: a waiver may not reach arbitrarily far into the past or the future. */
    private static final int MAX_YEARS_BACK = 5;
    private static final int MAX_YEARS_AHEAD = 1;

    public InterestWaiverServiceImpl(IDebtLedgerService ledgerService,
                                     IDebtWriteOffService writeOffService,
                                     InterestWaiverRepository waiverRepository,
                                     CustomerDebtRepository debtRepository,
                                     DebtLedgerRepository ledgerRepository,
                                     CustomerRepository customerRepository,
                                     IdempotencyService idempotencyService,
                                     DebtLimitsProperties limits,
                                     CurrentActor currentActor,
                                     Clock clock) {
        this.ledgerService = ledgerService;
        this.writeOffService = writeOffService;
        this.waiverRepository = waiverRepository;
        this.debtRepository = debtRepository;
        this.ledgerRepository = ledgerRepository;
        this.customerRepository = customerRepository;
        this.idempotencyService = idempotencyService;
        this.limits = limits;
        this.currentActor = currentActor;
        this.clock = clock;
    }

    @Override
    @Transactional
    public IdempotentResult<InterestWaiverResponse> create(CreateInterestWaiverRequest request,
                                                           String idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<Long> replay = idempotencyService.begin(idempotencyKey,
                    IdempotentEndpoint.INTEREST_WAIVER, idempotencyService.hash(request));
            if (replay.isPresent()) {
                return new IdempotentResult<>(findById(replay.get()), true);
            }
        }
        LocalDate today = LocalDate.now(clock);
        validate(request, today);
        requireAdminForAllScope(request);

        CustomerDebt scopedDebt = request.scope() == WaiverScope.DEBT
                ? debtRepository.findById(request.debtId())
                        .orElseThrow(() -> new DebtNotFoundException(request.debtId()))
                : null;
        Customer scopedCustomer = resolveCustomer(request, scopedDebt);

        InterestWaiver waiver = waiverRepository.saveAndFlush(new InterestWaiver(request.scope(),
                scopedCustomer, scopedDebt, request.fromDate(), request.toDate(), request.reason(),
                currentActor.name()));

        BigDecimal writtenOff = Money.ZERO;
        if (request.writesOffAlreadyAccrued() && request.fromDate().isBefore(today.plusDays(1))) {
            writtenOff = writeOffAlreadyAccrued(waiver, today);
        }

        log.info("interest_waiver_created id={} scope={} customerId={} debtId={} window={}..{} "
                        + "writtenOff={} actor={}", waiver.getId(), waiver.getScope(),
                scopedCustomer == null ? null : scopedCustomer.getId(),
                scopedDebt == null ? null : scopedDebt.getId(), request.fromDate(),
                request.toDate(), writtenOff.toPlainString(), waiver.getCreatedBy());
        if (idempotencyKey != null) {
            idempotencyService.complete(idempotencyKey, IdempotentEndpoint.INTEREST_WAIVER,
                    waiver.getId());
        }
        return new IdempotentResult<>(InterestWaiverResponse.from(waiver, writtenOff), false);
    }

    @Override
    @Transactional
    public InterestWaiverResponse revoke(Long waiverId, RevokeWaiverRequest request) {
        if (request.reason() == null || request.reason().isBlank()) {
            throw new DebtReasonRequiredException("Thu hồi phiếu miễn lãi phải có lý do");
        }
        InterestWaiver waiver = waiverRepository.findById(waiverId)
                .orElseThrow(() -> new WaiverNotFoundException(waiverId));
        if (waiver.getRevokedOn() != null) {
            throw new WaiverAlreadyRevokedException(waiverId, waiver.getRevokedOn());
        }
        // Forward-only (D19): today is the first day that accrues again; every earlier day of
        // the window stays waived and nothing already skipped is charged retroactively.
        waiver.revoke(LocalDate.now(clock), request.reason(), currentActor.name());
        log.info("interest_waiver_revoked id={} revokedOn={} actor={}", waiverId,
                waiver.getRevokedOn(), waiver.getRevokedBy());
        return InterestWaiverResponse.from(waiver);
    }

    @Override
    @Transactional(readOnly = true)
    public InterestWaiverResponse findById(Long waiverId) {
        return waiverRepository.findById(waiverId)
                .map(InterestWaiverResponse::from)
                .orElseThrow(() -> new WaiverNotFoundException(waiverId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InterestWaiverResponse> search(Long customerId, LocalDate activeOn,
                                               Pageable pageable) {
        return waiverRepository.search(customerId, activeOn, pageable)
                .map(InterestWaiverResponse::from);
    }

    // ── Validation ─────────────────────────────────────────────────────────────

    private static void validate(CreateInterestWaiverRequest request, LocalDate today) {
        if (request.reason() == null || request.reason().isBlank()) {
            throw new DebtReasonRequiredException("Miễn lãi phải có lý do");
        }
        if (request.toDate().isBefore(request.fromDate())) {
            throw new InvalidWaiverException("Ngày kết thúc phải sau hoặc bằng ngày bắt đầu");
        }
        // HIGH-S3: the window was unbounded, so fromDate=1900-01-01 toDate=9999-12-31 was a
        // legal request that neutralised all interest ever accrued and suppressed all future
        // accrual — and a revoke is forward-only (D19), so the future half was permanent.
        if (request.fromDate().isBefore(today.minusYears(MAX_YEARS_BACK))) {
            throw new InvalidWaiverException("Ngày bắt đầu không được trước "
                    + today.minusYears(MAX_YEARS_BACK));
        }
        if (request.toDate().isAfter(today.plusYears(MAX_YEARS_AHEAD))) {
            throw new InvalidWaiverException("Ngày kết thúc không được sau "
                    + today.plusYears(MAX_YEARS_AHEAD));
        }
        switch (request.scope()) {
            case DEBT -> {
                if (request.debtId() == null) {
                    throw new InvalidWaiverException("Miễn lãi theo khoản nợ cần debtId");
                }
            }
            case CUSTOMER -> {
                if (request.customerId() == null) {
                    throw new InvalidWaiverException("Miễn lãi theo khách hàng cần customerId");
                }
                if (request.debtId() != null) {
                    throw new InvalidWaiverException("Miễn lãi theo khách hàng không nhận debtId");
                }
            }
            case ALL -> {
                if (!request.confirmsAll()) {
                    throw new WaiverConfirmationRequiredException();
                }
                if (request.customerId() != null || request.debtId() != null) {
                    throw new InvalidWaiverException(
                            "Miễn lãi toàn bộ không nhận customerId hoặc debtId");
                }
            }
        }
    }

    /**
     * CRITICAL-S1: {@code scope=ALL} waives interest for the whole book, so it is owner-only.
     * The rule cannot live in one {@code @PreAuthorize} on the method (it depends on the body),
     * and the service is the last trusted decision point — it is also reachable from
     * {@code DebtDataInitializer}, which runs with no security context and is left alone.
     */
    private static void requireAdminForAllScope(CreateInterestWaiverRequest request) {
        if (request.scope() != WaiverScope.ALL) {
            return;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return;
        }
        boolean admin = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
        if (!admin) {
            throw new AccessDeniedException("Miễn lãi toàn bộ chỉ dành cho chủ cửa hàng");
        }
    }

    private Customer resolveCustomer(CreateInterestWaiverRequest request, CustomerDebt scopedDebt) {
        if (request.scope() == WaiverScope.ALL) {
            return null;
        }
        if (scopedDebt != null) {
            // The CHECK on debt_interest_waivers requires both ids for a DEBT-scoped row.
            return scopedDebt.getCustomer();
        }
        return customerRepository.findById(request.customerId())
                .orElseThrow(() -> new CustomerNotFoundException(request.customerId()));
    }

    // ── Backdating: a WRITE_OFF, never an edit of history (D19) ────────────────

    /**
     * Neutralises the interest already charged inside the window. One {@code WRITE_OFF} entry
     * per affected debt (a write-off is always about one debt); the waiver's
     * {@code write_off_id} links the first of them.
     */
    private BigDecimal writeOffAlreadyAccrued(InterestWaiver waiver, LocalDate today) {
        LocalDate to = waiver.getToDate().isAfter(today) ? today : waiver.getToDate();
        if (to.isBefore(waiver.getFromDate())) {
            return Money.ZERO;
        }
        BigDecimal total = Money.ZERO;
        for (Long customerId : affectedCustomerIds(waiver)) {
            Customer customer = ledgerService.lockCustomerForDebtWrite(customerId);
            for (CustomerDebt debt : debtRepository.findByCustomerIdForUpdate(customerId)) {
                if (!WaiverCoverage.appliesTo(waiver, debt)
                        || !Money.isPositive(debt.getInterestRemaining())) {
                    continue;
                }
                BigDecimal amount = AccruedInterestInWindow.compute(debt,
                        accrualEntries(debt.getId()), otherWaivers(waiver, debt),
                        waiver.getFromDate(), to);
                if (!Money.isPositive(amount)) {
                    continue;
                }
                DebtLedgerEntry entry = writeOffService.forgiveInterest(customer, debt, amount,
                        waiver.getReason(), today.atStartOfDay());
                if (waiver.getWriteOffEntry() == null) {
                    waiver.linkWriteOff(entry);
                }
                total = Money.of(total.add(amount));
            }
        }
        return total;
    }

    /**
     * HIGH-S3 / MEDIUM-5: a backdated {@code scope=ALL} waiver used to take a PESSIMISTIC_WRITE
     * lock on <em>every</em> customer with debt rows and hold all of them until commit — one
     * authenticated request could stop the counter from taking any payment. The lock set is now
     * capped; past the cap the call is refused rather than silently doing half the book, so the
     * operator waives per customer (or forward-only, which locks nothing).
     */
    private List<Long> affectedCustomerIds(InterestWaiver waiver) {
        return switch (waiver.getScope()) {
            case DEBT, CUSTOMER -> List.of(waiver.getCustomer().getId());
            case ALL -> {
                int cap = limits.maxAllScopeWriteOffCustomers();
                List<Long> ids = debtRepository
                        .findCustomerIdsWithDebtRows(PageRequest.of(0, cap + 1));
                if (ids.size() > cap) {
                    throw new InvalidWaiverException("Miễn lãi toàn bộ có hiệu lực lùi ngày chỉ "
                            + "áp dụng được cho tối đa " + cap + " khách hàng trong một lần; "
                            + "hãy miễn lãi theo từng khách hàng hoặc không lùi ngày");
                }
                yield ids;
            }
        };
    }

    private List<DebtLedgerEntry> accrualEntries(Long debtId) {
        return ledgerRepository.findByDebtIdAndEntryTypeOrderByIdAsc(debtId,
                DebtEntryType.INTEREST_ACCRUED);
    }

    /** Every other waiver that already covered this debt — those days were never charged. */
    private List<InterestWaiver> otherWaivers(InterestWaiver waiver, CustomerDebt debt) {
        List<InterestWaiver> others = new ArrayList<>(WaiverCoverage.applicableTo(
                waiverRepository.findCovering(debt.getCustomer().getId(), waiver.getFromDate(),
                        waiver.getToDate()), debt));
        others.removeIf(w -> w.getId().equals(waiver.getId()));
        return others;
    }
}
