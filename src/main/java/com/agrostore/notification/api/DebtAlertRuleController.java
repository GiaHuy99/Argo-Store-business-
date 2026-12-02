package com.agrostore.notification.api;

import com.agrostore.notification.api.dto.DebtAlertRuleRequest;
import com.agrostore.notification.api.dto.DebtAlertRuleResponse;
import com.agrostore.notification.api.dto.NotificationStatusResponse;
import com.agrostore.notification.api.dto.OverThresholdRow;
import com.agrostore.notification.api.dto.ToggleRuleRequest;
import com.agrostore.notification.config.TelegramProperties;
import com.agrostore.notification.service.DebtAlertDigestScheduler;
import com.agrostore.notification.service.DebtAlertRuleService;
import com.agrostore.notification.service.DebtAlertSweep;
import com.agrostore.notification.service.DebtOverThresholdService;
import com.agrostore.notification.service.TelegramNotifier;
import com.agrostore.system.api.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * NOTIF-01/02: the settings screen's API — the rules themselves, their on/off switches, and
 * a "send me a test message" button.
 *
 * <p>Reading is a clerk's business; changing when the shop gets warned about money is not,
 * so every write carries ADMIN or MANAGER. The Telegram credentials are never returned or
 * accepted here: they come from the environment, and the status endpoint reports only
 * whether they are present.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@Validated
@PreAuthorize("isAuthenticated()")
public class DebtAlertRuleController {

    private final DebtAlertRuleService ruleService;
    private final TelegramNotifier notifier;
    private final TelegramProperties telegramProperties;
    private final DebtAlertDigestScheduler digestScheduler;
    private final DebtAlertSweep sweep;
    private final DebtOverThresholdService overThresholdService;
    private final Clock clock;

    public DebtAlertRuleController(DebtAlertRuleService ruleService,
                                   TelegramNotifier notifier,
                                   TelegramProperties telegramProperties,
                                   DebtAlertDigestScheduler digestScheduler,
                                   DebtAlertSweep sweep,
                                   DebtOverThresholdService overThresholdService,
                                   Clock clock) {
        this.ruleService = ruleService;
        this.notifier = notifier;
        this.telegramProperties = telegramProperties;
        this.digestScheduler = digestScheduler;
        this.sweep = sweep;
        this.overThresholdService = overThresholdService;
        this.clock = clock;
    }

    @GetMapping("/status")
    public NotificationStatusResponse status() {
        return new NotificationStatusResponse(telegramProperties.configured(),
                ruleService.countEnabled(), ruleService.countAll());
    }

    @GetMapping("/debt-rules")
    public List<DebtAlertRuleResponse> list() {
        return ruleService.findAll().stream().map(DebtAlertRuleResponse::from).toList();
    }

    @PostMapping("/debt-rules")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<DebtAlertRuleResponse> create(@Valid @RequestBody DebtAlertRuleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(DebtAlertRuleResponse.from(ruleService.create(request)));
    }

    @PutMapping("/debt-rules/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public DebtAlertRuleResponse update(@PathVariable Long id,
                                        @Valid @RequestBody DebtAlertRuleRequest request) {
        return DebtAlertRuleResponse.from(ruleService.update(id, request));
    }

    /** The toggle the settings screen flips; no need to resend the thresholds. */
    @PatchMapping("/debt-rules/{id}/enabled")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public DebtAlertRuleResponse toggle(@PathVariable Long id,
                                        @Valid @RequestBody ToggleRuleRequest request) {
        return DebtAlertRuleResponse.from(ruleService.setEnabled(id, request.enabled()));
    }

    @DeleteMapping("/debt-rules/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        ruleService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** Proves the bot token and chat id actually work, before the shop relies on them. */
    @PostMapping("/test")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<NotificationStatusResponse> sendTest() {
        boolean sent = notifier.send("✅ <b>ArgoStore</b> — kết nối Telegram thành công.");
        return ResponseEntity.status(sent ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .body(new NotificationStatusResponse(telegramProperties.configured(),
                        ruleService.countEnabled(), ruleService.countAll()));
    }

    /**
     * Who is over a threshold right now — the "nợ vượt ngưỡng" page.
     *
     * <p>Recomputed on every request rather than read from the alert latches, so it also
     * catches customers who were already over the line before a rule was switched on. Reading
     * is staff-wide: this is a work list, not a setting.
     *
     * @param ruleId      narrow to one rule, or null for every enabled rule
     * @param overdueOnly keep only customers whose oldest debt is already past due
     */
    @GetMapping("/over-threshold")
    public PageResponse<OverThresholdRow> overThreshold(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Long ruleId,
            @RequestParam(defaultValue = "false") boolean overdueOnly) {
        return overThresholdService.find(page, size, ruleId, overdueOnly);
    }

    /**
     * Sends the whole "đang vượt ngưỡng" list to Telegram now.
     *
     * <p>Separate from {@code /evaluate}: that one reports crossings it has just witnessed and
     * stays silent when every rule is already latched, which is precisely when the shop still
     * wants to see the list.
     */
    @PostMapping("/over-threshold/send")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public DebtOverThresholdService.ListSummary sendOverThresholdList() {
        return overThresholdService.sendList();
    }

    /**
     * Re-checks every customer who owes something against the current rules.
     *
     * <p>Needed whenever balances arrive without a sale to announce them — seeded or imported
     * data — and handy right after lowering a threshold or switching a rule on.
     */
    @PostMapping("/evaluate")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public DebtAlertSweep.SweepSummary evaluateEveryone() {
        return sweep.run();
    }

    /** Runs the morning digest now. Ops button, and how the shop previews the 07:00 message. */
    @PostMapping("/digest/run")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public DebtAlertDigestScheduler.DigestSummary runDigest() {
        return digestScheduler.runFor(LocalDate.now(clock.withZone(DebtAlertDigestScheduler.ZONE)));
    }
}
