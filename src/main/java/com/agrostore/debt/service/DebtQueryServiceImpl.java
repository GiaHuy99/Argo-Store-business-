package com.agrostore.debt.service;

import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.persistence.CustomerCrop;
import com.agrostore.customers.repository.CustomerCropRepository;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.debt.api.dto.CustomerDebtListResponse;
import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.DebtLedgerEntryResponse;
import com.agrostore.debt.api.dto.DebtLookupResponse;
import com.agrostore.debt.api.dto.DebtRowResponse;
import com.agrostore.debt.api.dto.DebtStatementResponse;
import com.agrostore.debt.api.dto.DebtStatementResponse.DebtStatementLineResponse;
import com.agrostore.debt.api.dto.DebtSummaryResponse;
import com.agrostore.debt.api.dto.OverdueCustomerResponse;
import com.agrostore.debt.api.dto.OverdueCustomerResponse.HarvestCrop;
import com.agrostore.debt.config.DebtLimitsProperties;
import com.agrostore.debt.exception.DebtQueryTooBroadException;
import com.agrostore.debt.domain.DebtBalanceAssembler.DebtProjection;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.repository.CustomerDebtListAggregate;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.DebtRowAggregate;
import com.agrostore.debt.repository.LastPaymentAggregate;
import com.agrostore.debt.repository.DebtLedgerRepository;
import com.agrostore.debt.repository.DebtPaymentRepository;
import com.agrostore.debt.repository.OverdueDebtAggregate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Read side of the debt module (DEBT-02, DEBT-04, DEBT-10, DEBT-11).
 *
 * <p>Every query here is bounded: the lookup answers from the {@code customers} balance
 * caches plus <em>one</em> aggregate query over the overdue debts of the ten customers it
 * found, and the overdue list aggregates in SQL and pages. That is what keeps both under a
 * second with 500 customers × 20 debts (contracts §H "Lookup speed").
 */
@Service
public class DebtQueryServiceImpl implements IDebtQueryService {

    private static final LocalDateTime FAR_PAST = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final LocalDateTime FAR_FUTURE = LocalDateTime.of(9999, 12, 31, 23, 59, 59);
    /** MEDIUM-S7: shorter than this is enumeration, not a search. */
    private static final int MIN_LOOKUP_LENGTH = 2;
    /** MEDIUM-S7: the escape character of {@code searchByNameOrPhoneEscaped}. */
    private static final char LIKE_ESCAPE = '!';

    private final CustomerRepository customerRepository;
    private final CustomerDebtRepository debtRepository;
    private final DebtLedgerRepository ledgerRepository;
    private final DebtPaymentRepository paymentRepository;
    private final CustomerCropRepository cropRepository;
    private final IDebtLedgerService ledgerService;
    private final DebtLimitsProperties limits;
    private final Clock clock;

    public DebtQueryServiceImpl(CustomerRepository customerRepository,
                                CustomerDebtRepository debtRepository,
                                DebtLedgerRepository ledgerRepository,
                                DebtPaymentRepository paymentRepository,
                                CustomerCropRepository cropRepository,
                                IDebtLedgerService ledgerService,
                                DebtLimitsProperties limits,
                                Clock clock) {
        this.customerRepository = customerRepository;
        this.debtRepository = debtRepository;
        this.ledgerRepository = ledgerRepository;
        this.paymentRepository = paymentRepository;
        this.cropRepository = cropRepository;
        this.ledgerService = ledgerService;
        this.limits = limits;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DebtLookupResponse> lookup(String query, int limit) {
        // MEDIUM-S7: a one-character query (or a bare "%") is an enumeration primitive and a
        // full scan, not a lookup. The 2-character minimum is enforced here, not only by the
        // frontend's debounce.
        String term = query == null ? "" : query.trim();
        if (term.length() < MIN_LOOKUP_LENGTH) {
            return List.of();
        }
        String escaped = escapeLike(term);
        List<Customer> matches = customerRepository
                .searchByNameOrPhoneEscaped("%" + escaped + "%", escaped + "%",
                        PageRequest.of(0, limit))
                .getContent();
        if (matches.isEmpty()) {
            return List.of();
        }
        LocalDate today = LocalDate.now(clock);
        Map<Long, OverdueDebtAggregate> overdue = overdueByCustomer(
                matches.stream().map(Customer::getId).toList(), today);

        return matches.stream().map(customer -> {
            OverdueDebtAggregate row = overdue.get(customer.getId());
            return new DebtLookupResponse(
                    customer.getId(),
                    customer.getFullName(),
                    customer.getPhone(),
                    clampAtZero(customer.debtBalance()),
                    Money.of(customer.getDebtPrepaid()),
                    row == null ? Money.ZERO : Money.of(row.overdueAmount()),
                    row == null ? 0L : daysBetween(row.oldestDueDate(), today),
                    row == null ? null : row.oldestDueDate());
        }).toList();
    }

    /**
     * The store-wide debt list. Two queries per page whatever the size of the book: the grouped
     * aggregate over {@code customer_debts} joined to the {@code customers} caches, then the
     * newest payment date of exactly the customers on this page. The ledger is never walked and
     * nothing here writes or locks.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<CustomerDebtListResponse> debtList(String q, DebtListStatus status,
                                                    BigDecimal minBalance, DebtListSort sort,
                                                    Pageable pageable) {
        LocalDate today = LocalDate.now(clock);
        String term = q == null ? "" : q.trim();
        // MEDIUM-S7: the same matching semantics as the DEBT-04 lookup — % and _ are literal and
        // the phone side is a prefix match. "%" as the pattern means "no filter", not "any".
        String namePattern = "%";
        String phonePrefix = "%";
        if (!term.isEmpty()) {
            String escaped = escapeLike(term);
            namePattern = "%" + escaped + "%";
            phonePrefix = escaped + "%";
        }
        DebtListStatus effectiveStatus = status == null ? DebtListStatus.ALL : status;
        DebtListSort effectiveSort = sort == null ? DebtListSort.BALANCE : sort;
        BigDecimal floor = minBalance == null || minBalance.signum() < 0
                ? Money.ZERO : Money.of(minBalance);

        Page<CustomerDebtListAggregate> page = debtRepository.findDebtList(
                namePattern, phonePrefix, floor,
                effectiveStatus == DebtListStatus.WITH_CREDIT,
                effectiveStatus == DebtListStatus.OVERDUE,
                effectiveStatus == DebtListStatus.CURRENT,
                today, effectiveSort.token(), pageable);
        if (page.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, page.getTotalElements());
        }

        List<Long> ids = page.getContent().stream()
                .map(CustomerDebtListAggregate::customerId).toList();
        Map<Long, LocalDate> lastPayments = paymentRepository.aggregateLastPayment(ids).stream()
                .filter(row -> row.lastPaymentOn() != null)
                .collect(Collectors.toMap(LastPaymentAggregate::customerId,
                        LastPaymentAggregate::lastPaymentOn));

        List<CustomerDebtListResponse> content = page.getContent().stream()
                .map(row -> CustomerDebtListResponse.of(
                        row,
                        // D6: principal + interest - store credit, never negative.
                        clampAtZero(Money.of(row.principalRemaining())
                                .add(Money.of(row.interestRemaining()))
                                .subtract(Money.of(row.storeCredit()))),
                        daysBetween(row.oldestDueDate(), today),
                        lastPayments.get(row.customerId())))
                .toList();
        return new PageImpl<>(content, pageable, page.getTotalElements());
    }

    /**
     * The store-wide per-debt list. One query per page whatever the size of the book: the debt
     * rows joined to their customer in SQL, with every optional filter pushed down. Settled and
     * written-off debts are included unless {@code status} narrows them away. Nothing here
     * writes, locks or walks the ledger.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<DebtRowResponse> debtRows(String q, Long customerId, DebtStatus status,
                                          boolean overdueOnly, DebtRowSort sort,
                                          Pageable pageable) {
        LocalDate today = LocalDate.now(clock);
        String term = q == null ? "" : q.trim();
        // MEDIUM-S7: the same matching semantics as the DEBT-04 lookup and the customer-level
        // list — % and _ are literal and the phone side is a prefix match.
        String namePattern = "%";
        String phonePrefix = "%";
        if (!term.isEmpty()) {
            String escaped = escapeLike(term);
            namePattern = "%" + escaped + "%";
            phonePrefix = escaped + "%";
        }
        DebtRowSort effectiveSort = sort == null ? DebtRowSort.DUE_DATE : sort;
        // The filters are switched by flags so no null is ever bound: the sentinels below are
        // only read when their flag is false.
        boolean anyCustomer = customerId == null;
        boolean anyStatus = status == null;

        Page<DebtRowAggregate> page = debtRepository.findDebtRows(
                namePattern, phonePrefix,
                anyCustomer, anyCustomer ? -1L : customerId,
                anyStatus, anyStatus ? DebtStatus.OPEN : status,
                overdueOnly, today, effectiveSort.token(), pageable);

        List<DebtRowResponse> content = page.getContent().stream()
                .map(row -> {
                    BigDecimal balance = Money.of(row.principalRemaining())
                            .add(Money.of(row.interestRemaining()));
                    boolean overdue = row.status() == DebtStatus.OPEN
                            && Money.isPositive(balance)
                            && row.dueDate() != null && row.dueDate().isBefore(today);
                    return DebtRowResponse.of(row, balance,
                            overdue ? daysBetween(row.dueDate(), today) : 0L);
                })
                .toList();
        return new PageImpl<>(content, pageable, page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public DebtSummaryResponse summary(Long customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        DebtProjection projection = ledgerService.project(customerId);
        return DebtSummaryResponse.of(customer, projection,
                paymentRepository.findFirstByCustomerIdOrderByPaidOnDescIdDesc(customerId)
                        .orElse(null));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DebtLedgerEntryResponse> ledger(Long customerId, LocalDate from, LocalDate to,
                                                 DebtEntryType type, Pageable pageable) {
        requireCustomer(customerId);
        LocalDateTime start = from == null ? FAR_PAST : from.atStartOfDay();
        LocalDateTime end = to == null ? FAR_FUTURE : to.atTime(23, 59, 59);
        Page<DebtLedgerEntry> page = type == null
                ? ledgerRepository.searchByPeriod(customerId, start, end, pageable)
                : ledgerRepository.searchByPeriodAndType(customerId, start, end, type, pageable);
        return page.map(DebtLedgerEntryResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerDebtResponse> debts(Long customerId, DebtStatus status) {
        requireCustomer(customerId);
        // HIGH-3: bounded. The FIFO prefix is what the next payment will hit, so truncating the
        // tail of a pathological book still answers the question this endpoint exists for.
        Pageable cap = PageRequest.of(0, limits.maxDebtRows());
        List<CustomerDebt> debts = status == null
                ? debtRepository.findByCustomerIdFifo(customerId, cap)
                : debtRepository.findByCustomerIdAndStatusFifo(customerId, status, cap);
        return debts.stream().map(CustomerDebtResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public DebtStatementResponse statement(Long customerId, LocalDate from, LocalDate to) {
        Customer customer = requireCustomer(customerId);
        LocalDate periodFrom = from == null ? LocalDate.now(clock).withDayOfMonth(1) : from;
        LocalDate periodTo = to == null ? LocalDate.now(clock) : to;
        if (periodTo.isBefore(periodFrom)) {
            throw new DebtQueryTooBroadException("Ngày kết thúc phải sau hoặc bằng ngày bắt đầu");
        }
        // HIGH-3: from/to are client-controlled and one debt accrues one INTEREST_ACCRUED entry
        // per nightly run, so ?from=2000-01-01 was an unbounded query and an unbounded response.
        long days = ChronoUnit.DAYS.between(periodFrom, periodTo) + 1;
        if (days > limits.maxStatementDays()) {
            throw new DebtQueryTooBroadException("Kỳ sao kê tối đa " + limits.maxStatementDays()
                    + " ngày, hãy thu hẹp khoảng thời gian");
        }
        LocalDateTime start = periodFrom.atStartOfDay();
        LocalDateTime end = periodTo.atTime(23, 59, 59);

        // HIGH-2: the opening balance is the signed sum of everything that happened before the
        // period, and the running balance is that figure plus each line's amount in event order.
        // The stored balance_after cannot be used for either: it is the balance at *insertion*
        // time, monotonic in id only, while this module back-dates occurred_at by design (an
        // opening balance at opened_on, a receipt at a past paid_on). Reporting balance_after
        // over an occurred_at slice produced statements that opened higher than they closed.
        BigDecimal openingBalance = Money.of(ledgerRepository.sumAmountBefore(customerId, start));

        // One row over the cap is fetched deliberately: it is the difference between "this is
        // the whole period" and a silently truncated statement that would not add up.
        List<DebtLedgerEntry> entries = ledgerRepository.findStatementLines(customerId, start, end,
                PageRequest.of(0, limits.maxStatementLines() + 1));
        if (entries.size() > limits.maxStatementLines()) {
            throw new DebtQueryTooBroadException("Kỳ sao kê có quá " + limits.maxStatementLines()
                    + " dòng, hãy thu hẹp khoảng thời gian");
        }

        Map<DebtEntryType, BigDecimal> totals = new EnumMap<>(DebtEntryType.class);
        List<DebtStatementLineResponse> lines = new ArrayList<>(entries.size());
        BigDecimal closing = openingBalance;
        for (DebtLedgerEntry entry : entries) {
            totals.merge(entry.getEntryType(), entry.getAmount().abs(),
                    (a, b) -> Money.of(a.add(b)));
            closing = Money.of(closing.add(entry.getAmount()));
            lines.add(new DebtStatementLineResponse(DebtLedgerEntryResponse.from(entry), closing));
        }

        return new DebtStatementResponse(customer.getId(), customer.getFullName(),
                periodFrom, periodTo, openingBalance, closing,
                total(totals, DebtEntryType.SALE_DEBT),
                total(totals, DebtEntryType.OPENING_BALANCE),
                total(totals, DebtEntryType.INTEREST_ACCRUED),
                Money.of(total(totals, DebtEntryType.PAYMENT)
                        .subtract(total(totals, DebtEntryType.PAYMENT_REVERSAL))),
                total(totals, DebtEntryType.WRITE_OFF),
                total(totals, DebtEntryType.RETURN_CREDIT),
                total(totals, DebtEntryType.PREPAID_APPLIED),
                List.copyOf(lines));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OverdueCustomerResponse> overdue(int minDaysOverdue, int harvestMonthsAhead,
                                                  Pageable pageable) {
        LocalDate today = LocalDate.now(clock);
        Page<OverdueDebtAggregate> page = debtRepository.findOverdue(
                today, today.minusDays(Math.max(0, minDaysOverdue)), pageable);
        if (page.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, page.getTotalElements());
        }

        List<Long> ids = page.getContent().stream().map(OverdueDebtAggregate::customerId).toList();
        Map<Long, Customer> customers = customerRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Customer::getId, Function.identity()));

        // CRM-03 join: the crops of exactly these customers, one query, then filtered to the
        // requested harvest window in Java (the month list wraps around December).
        Set<Integer> window = harvestWindow(today, harvestMonthsAhead);
        Map<Long, List<HarvestCrop>> cropsByCustomer = new HashMap<>();
        for (CustomerCrop crop : cropRepository.findByCustomerIdIn(ids)) {
            cropsByCustomer
                    .computeIfAbsent(crop.getCustomer().getId(), k -> new ArrayList<>())
                    .add(new HarvestCrop(crop.getId(), crop.getCropType(),
                            crop.getExpectedHarvestMonth()));
        }

        List<OverdueCustomerResponse> content = page.getContent().stream().map(row -> {
            Customer customer = customers.get(row.customerId());
            List<HarvestCrop> crops = cropsByCustomer.getOrDefault(row.customerId(), List.of());
            boolean harvestSoon = crops.stream()
                    .anyMatch(crop -> crop.expectedHarvestMonth() != null
                            && window.contains(crop.expectedHarvestMonth()));
            return new OverdueCustomerResponse(
                    row.customerId(),
                    customer == null ? null : customer.getFullName(),
                    customer == null ? null : customer.getPhone(),
                    customer == null ? Money.ZERO : clampAtZero(customer.debtBalance()),
                    Money.of(row.overdueAmount()),
                    daysBetween(row.oldestDueDate(), today),
                    row.oldestDueDate(),
                    row.overdueDebtCount() == null ? 0 : row.overdueDebtCount().intValue(),
                    harvestSoon,
                    harvestMonthsAhead,
                    List.copyOf(crops));
        }).toList();
        return new PageImpl<>(content, pageable, page.getTotalElements());
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /** MEDIUM-S7: {@code %}, {@code _} and the escape character itself become literals. */
    private static String escapeLike(String term) {
        StringBuilder out = new StringBuilder(term.length() + 4);
        for (char c : term.toCharArray()) {
            if (c == LIKE_ESCAPE || c == '%' || c == '_') {
                out.append(LIKE_ESCAPE);
            }
            out.append(c);
        }
        return out.toString();
    }

    private Customer requireCustomer(Long customerId) {
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
    }

    private Map<Long, OverdueDebtAggregate> overdueByCustomer(List<Long> ids, LocalDate today) {
        return debtRepository.aggregateOverdue(ids, today).stream()
                .collect(Collectors.toMap(OverdueDebtAggregate::customerId, Function.identity()));
    }

    /** The CRM-03 window: this month plus the next {@code monthsAhead} months (CRM-03 §). */
    private static Set<Integer> harvestWindow(LocalDate today, int monthsAhead) {
        return IntStream.rangeClosed(0, Math.max(0, monthsAhead))
                .mapToObj(i -> ((today.getMonthValue() - 1 + i) % 12) + 1)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static BigDecimal total(Map<DebtEntryType, BigDecimal> totals, DebtEntryType type) {
        return totals.getOrDefault(type, Money.ZERO);
    }

    private static long daysBetween(LocalDate dueDate, LocalDate today) {
        if (dueDate == null || !dueDate.isBefore(today)) {
            return 0L;
        }
        return ChronoUnit.DAYS.between(dueDate, today);
    }

    /** Store credit is never reported as a negative balance (D6, §F). */
    private static BigDecimal clampAtZero(BigDecimal value) {
        BigDecimal money = Money.of(value);
        return Money.isNegative(money) ? Money.ZERO : money;
    }
}
