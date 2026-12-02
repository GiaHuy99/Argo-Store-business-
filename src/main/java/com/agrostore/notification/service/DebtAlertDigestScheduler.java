package com.agrostore.notification.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.repository.OverdueDebtAggregate;
import com.agrostore.notification.api.dto.OverThresholdRow;
import com.agrostore.notification.persistence.DebtAlertState;
import com.agrostore.notification.repository.DebtAlertStateRepository;
import com.agrostore.system.api.PageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * NOTIF-03: the 07:00 Asia/Ho_Chi_Minh summary — what crossed a threshold since the last
 * run, and who is still past due.
 *
 * <p>It exists alongside the realtime alert rather than instead of it: the realtime message
 * answers "act now", the digest answers "what does the book look like this morning", and it
 * is also the net that catches anything the realtime path could not report (Telegram down,
 * or an alert that fired at 00:05 during the interest run when nobody was looking).
 */
@Component
public class DebtAlertDigestScheduler {

    private static final Logger log = LoggerFactory.getLogger(DebtAlertDigestScheduler.class);

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Enough to act on before the shop opens; the full list lives on the debt screen. */
    private static final int MAX_OVERDUE_LINES = 15;

    /** Same reasoning for the over-threshold section: a phone, not a report. */
    private static final int MAX_THRESHOLD_LINES = 10;

    private final DebtAlertStateRepository stateRepository;
    private final DebtOverThresholdService overThresholdService;
    private final CustomerDebtRepository debtRepository;
    private final CustomerRepository customerRepository;
    private final TelegramNotifier notifier;
    private final Clock clock;

    public DebtAlertDigestScheduler(DebtAlertStateRepository stateRepository,
                                    DebtOverThresholdService overThresholdService,
                                    CustomerDebtRepository debtRepository,
                                    CustomerRepository customerRepository,
                                    TelegramNotifier notifier,
                                    Clock clock) {
        this.stateRepository = stateRepository;
        this.overThresholdService = overThresholdService;
        this.debtRepository = debtRepository;
        this.customerRepository = customerRepository;
        this.notifier = notifier;
        this.clock = clock;
    }

    @Scheduled(cron = "0 0 7 * * ?", zone = "Asia/Ho_Chi_Minh")
    public void morningDigest() {
        try {
            runFor(LocalDate.now(clock.withZone(ZONE)));
        } catch (RuntimeException e) {
            log.error("debt_digest_failed", e);
        }
    }

    /** Builds and sends one digest. Exposed so ops and tests can run it on demand. */
    @Transactional
    public DigestSummary runFor(LocalDate today) {
        // The current list, not the crossings since the last run: once every rule is latched
        // nothing is "new", and a crossing-based digest would fall silent while the same
        // customers are still over the line.
        PageResponse<OverThresholdRow> over =
                overThresholdService.find(0, MAX_THRESHOLD_LINES, null, false);
        List<String> overdue = overdueLines(today);

        // Nobody is over and nobody is late: stay quiet rather than train the shop to ignore
        // a daily "all clear".
        if (over.totalElements() == 0 && overdue.isEmpty()) {
            log.info("debt_digest_skipped today={} reason=nothing_to_report", today);
            return new DigestSummary(today, 0, 0, false);
        }

        boolean sent = notifier.send(DebtAlertMessages.digest(over.content(),
                over.totalElements(), overdue, LocalDateTime.now(clock)));

        // The latches are still marked: the column records that the shop has been told about
        // each crossing, which is what keeps the realtime alerts from repeating themselves.
        stateRepository.findPendingDigest().forEach(DebtAlertState::markReportedInDigest);

        log.info("debt_digest_run today={} overThreshold={} overdue={} sent={}",
                today, over.totalElements(), overdue.size(), sent);
        return new DigestSummary(today, (int) over.totalElements(), overdue.size(), sent);
    }

    private List<String> overdueLines(LocalDate today) {
        // cutoff == today: every customer whose oldest unpaid debt is already past due.
        List<OverdueDebtAggregate> rows = debtRepository
                .findOverdue(today, today, PageRequest.of(0, MAX_OVERDUE_LINES))
                .getContent();
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, Customer> byId = customerRepository
                .findAllById(rows.stream().map(OverdueDebtAggregate::customerId).toList())
                .stream()
                .collect(Collectors.toMap(Customer::getId, Function.identity()));

        return rows.stream().map(row -> {
            Customer customer = byId.get(row.customerId());
            String name = customer == null ? "#" + row.customerId() : customer.getFullName();
            long days = ChronoUnit.DAYS.between(row.oldestDueDate(), today);
            return TelegramNotifier.escape(name) + " — <b>" + VndFormat.of(row.overdueAmount())
                    + "</b> (quá hạn " + days + " ngày)";
        }).toList();
    }

    public record DigestSummary(LocalDate today, int customersOverThreshold,
                                int overdueCustomers, boolean sent) {
    }
}
