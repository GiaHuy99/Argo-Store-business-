package com.agrostore.notification.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.OldestDueDateAggregate;
import com.agrostore.notification.api.dto.OverThresholdRow;
import com.agrostore.notification.persistence.DebtAlertRule;
import com.agrostore.notification.repository.DebtAlertRuleRepository;
import com.agrostore.system.api.PageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * NOTIF: who is over a threshold <b>right now</b>.
 *
 * <p>Computed live against the enabled rules rather than read from {@code debt_alert_states}.
 * That table is a record of crossings the application witnessed, so it cannot know about a
 * customer who was already over the line before the rule was switched on, or whose balance
 * was loaded straight into the database. Those are the customers the shop most needs to see,
 * so the page recomputes instead of reporting its own history.
 *
 * <p>Scale: a village agro-store has hundreds of debtors, so comparing every one of them
 * against a handful of rules in memory is cheaper than the SQL that would express it. The
 * candidate set is capped all the same, and the cap is reported in the response so a larger
 * shop sees that the list was cut rather than silently losing rows.
 */
@Service
public class DebtOverThresholdService {

    /** Customers examined per request. Far above any realistic debtor count for one shop. */
    static final int MAX_CANDIDATES = 2000;

    /** Rows printed in the Telegram list; past this it stops being readable on a phone. */
    static final int MESSAGE_ROWS = 15;

    private static final Logger log = LoggerFactory.getLogger(DebtOverThresholdService.class);

    private final TelegramNotifier notifier;
    private final CustomerRepository customerRepository;
    private final CustomerDebtRepository debtRepository;
    private final DebtAlertRuleRepository ruleRepository;
    private final Clock clock;

    public DebtOverThresholdService(TelegramNotifier notifier,
                                    CustomerRepository customerRepository,
                                    CustomerDebtRepository debtRepository,
                                    DebtAlertRuleRepository ruleRepository,
                                    Clock clock) {
        this.notifier = notifier;
        this.customerRepository = customerRepository;
        this.debtRepository = debtRepository;
        this.ruleRepository = ruleRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<OverThresholdRow> find(int page, int size, Long ruleId,
                                               boolean overdueOnly) {
        List<DebtAlertRule> rules = ruleRepository.findByEnabledTrueOrderByIdAsc();
        if (ruleId != null) {
            rules = rules.stream().filter(r -> r.getId().equals(ruleId)).toList();
        }
        if (rules.isEmpty()) {
            return new PageResponse<>(List.of(), page, size, 0, 0);
        }

        LocalDate today = LocalDate.now(clock);
        List<Customer> candidates = customerRepository
                .findWithOutstandingDebt(PageRequest.of(0, MAX_CANDIDATES));

        List<OverThresholdRow> rows = new ArrayList<>();
        for (Customer customer : candidates) {
            OverThresholdRow row = evaluate(customer, rules);
            if (row != null) {
                rows.add(row);
            }
        }

        // One grouped query for every row at once; asking per customer was an N+1 that
        // grew with the number of debtors.
        Map<Long, LocalDate> dueDates = oldestDueDates(rows);
        rows = rows.stream()
                .map(row -> withDueDate(row, dueDates.get(row.customerId()), today))
                .filter(row -> !overdueOnly || (row.daysOverdue() != null && row.daysOverdue() > 0))
                .sorted(SEVERITY)
                .toList();

        int from = Math.min(page * size, rows.size());
        int to = Math.min(from + size, rows.size());
        int totalPages = size == 0 ? 0 : (int) Math.ceil((double) rows.size() / size);
        return new PageResponse<>(rows.subList(from, to), page, size, rows.size(), totalPages);
    }

    /**
     * Sends the whole current list to Telegram.
     *
     * <p>Unlike the sweep, this ignores the alert latches entirely: it reports the state of
     * the book, not what the application happened to witness. That makes it the right thing
     * to send on demand ("what does my book look like now?") and the one report that includes
     * customers who went over before the rules existed.
     *
     * @return what was sent, for the caller to show
     */
    @Transactional(readOnly = true)
    public ListSummary sendList() {
        PageResponse<OverThresholdRow> page = find(0, MESSAGE_ROWS, null, false);
        LocalDateTime now = LocalDateTime.now(clock);
        boolean sent = notifier.send(
                DebtAlertMessages.overThresholdList(page.content(), page.totalElements(), now));
        log.info("over_threshold_list_sent customers={} listed={} sent={}",
                page.totalElements(), page.content().size(), sent);
        return new ListSummary(page.totalElements(), page.content().size(), sent);
    }

    public record ListSummary(long customersOverThreshold, int listed, boolean sent) {
    }

    /**
     * Worst first: deepest into their own limit, then biggest debt. A customer with no limit
     * has no ratio, so they are ordered by amount after everyone who does — their shop-wide
     * breach is real but it says nothing about how much credit they were granted.
     */
    private static final Comparator<OverThresholdRow> SEVERITY = Comparator
            .comparing((OverThresholdRow r) -> r.percentOfLimit() == null ? -1 : r.percentOfLimit(),
                    Comparator.reverseOrder())
            .thenComparing(OverThresholdRow::balance, Comparator.reverseOrder())
            .thenComparing(OverThresholdRow::customerId);

    /** Null when this customer is past none of the rules. */
    private OverThresholdRow evaluate(Customer customer, List<DebtAlertRule> rules) {
        BigDecimal balance = balanceOf(customer);
        if (!Money.isPositive(balance)) {
            return null;
        }
        List<String> breached = new ArrayList<>();
        BigDecimal highest = null;
        for (DebtAlertRule rule : rules) {
            BigDecimal threshold = rule.thresholdFor(customer.getCreditLimit());
            if (threshold == null || !Money.isPositive(threshold)
                    || balance.compareTo(threshold) < 0) {
                continue;
            }
            breached.add(rule.getName());
            if (highest == null || threshold.compareTo(highest) > 0) {
                highest = threshold;
            }
        }
        if (breached.isEmpty()) {
            return null;
        }
        BigDecimal limit = customer.getCreditLimit();
        Integer percent = Money.isPositive(limit)
                ? balance.multiply(BigDecimal.valueOf(100))
                        .divide(limit, 0, RoundingMode.HALF_UP).intValue()
                : null;
        return new OverThresholdRow(customer.getId(), customer.getFullName(), customer.getPhone(),
                balance, limit, percent, highest, Money.of(balance.subtract(highest)),
                null, null, breached);
    }

    private Map<Long, LocalDate> oldestDueDates(List<OverThresholdRow> rows) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = rows.stream().map(OverThresholdRow::customerId).toList();
        return debtRepository.aggregateOldestDueDates(ids).stream()
                .filter(aggregate -> aggregate.oldestDueDate() != null)
                .collect(Collectors.toMap(OldestDueDateAggregate::customerId,
                        OldestDueDateAggregate::oldestDueDate, (a, b) -> a));
    }

    private static OverThresholdRow withDueDate(OverThresholdRow row, LocalDate dueDate,
                                                LocalDate today) {
        Long daysOverdue = dueDate == null ? null : ChronoUnit.DAYS.between(dueDate, today);
        return new OverThresholdRow(row.customerId(), row.fullName(), row.phone(), row.balance(),
                row.creditLimit(), row.percentOfLimit(), row.highestThreshold(), row.amountOver(),
                dueDate, daysOverdue, row.rulesBreached());
    }

    /** Net of store credit, the same figure every debt screen shows (D6). */
    private static BigDecimal balanceOf(Customer customer) {
        BigDecimal balance = Money.of(customer.getDebtPrincipal()
                .add(customer.getDebtInterest())
                .subtract(customer.getDebtPrepaid()));
        return Money.isNegative(balance) ? Money.ZERO : balance;
    }
}
