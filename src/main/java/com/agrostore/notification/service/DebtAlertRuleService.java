package com.agrostore.notification.service;

import com.agrostore.notification.api.dto.DebtAlertRuleRequest;
import com.agrostore.notification.persistence.DebtAlertRule;
import com.agrostore.notification.repository.DebtAlertRuleRepository;
import com.agrostore.notification.repository.DebtAlertStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.List;

/** CRUD behind {@code /api/v1/notifications/debt-rules}. */
@Service
public class DebtAlertRuleService {

    private static final Logger log = LoggerFactory.getLogger(DebtAlertRuleService.class);

    private final DebtAlertRuleRepository ruleRepository;
    private final DebtAlertStateRepository stateRepository;

    public DebtAlertRuleService(DebtAlertRuleRepository ruleRepository,
                                DebtAlertStateRepository stateRepository) {
        this.ruleRepository = ruleRepository;
        this.stateRepository = stateRepository;
    }

    @Transactional(readOnly = true)
    public List<DebtAlertRule> findAll() {
        return ruleRepository.findAllByOrderByIdAsc();
    }

    @Transactional(readOnly = true)
    public long countEnabled() {
        return ruleRepository.findByEnabledTrueOrderByIdAsc().size();
    }

    @Transactional(readOnly = true)
    public long countAll() {
        return ruleRepository.count();
    }

    @Transactional
    public DebtAlertRule create(DebtAlertRuleRequest request) {
        requireCoherent(request);
        requireNameFree(request.name(), null);
        DebtAlertRule rule = ruleRepository.save(new DebtAlertRule(request.name().trim(),
                request.ruleType(), request.thresholdAmount(), request.thresholdPercent(),
                request.enabled()));
        log.info("debt_alert_rule_created id={} name={} type={} enabled={}",
                rule.getId(), rule.getName(), rule.getRuleType(), rule.isEnabled());
        return rule;
    }

    @Transactional
    public DebtAlertRule update(Long id, DebtAlertRuleRequest request) {
        requireCoherent(request);
        requireNameFree(request.name(), id);
        DebtAlertRule rule = require(id);
        rule.update(request.name().trim(), request.ruleType(), request.thresholdAmount(),
                request.thresholdPercent(), request.enabled());
        // The thresholds just moved, so every latch this rule holds is about a comparison
        // that no longer exists. Clearing them re-arms the rule against the new numbers
        // instead of leaving customers silently suppressed.
        clearLatches(id);
        log.info("debt_alert_rule_updated id={} type={} enabled={}",
                id, rule.getRuleType(), rule.isEnabled());
        return rule;
    }

    @Transactional
    public DebtAlertRule setEnabled(Long id, boolean enabled) {
        DebtAlertRule rule = require(id);
        rule.setEnabled(enabled);
        if (!enabled) {
            // Turning a rule off and on again should alert on whoever is over the line then,
            // not stay quiet because a latch survived the pause.
            clearLatches(id);
        }
        log.info("debt_alert_rule_toggled id={} enabled={}", id, enabled);
        return rule;
    }

    @Transactional
    public void delete(Long id) {
        DebtAlertRule rule = require(id);
        ruleRepository.delete(rule); // debt_alert_states cascades
        log.info("debt_alert_rule_deleted id={}", id);
    }

    private void clearLatches(Long ruleId) {
        stateRepository.deleteByRuleId(ruleId);
    }

    private DebtAlertRule require(Long id) {
        return ruleRepository.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy quy tắc cảnh báo"));
    }

    private void requireCoherent(DebtAlertRuleRequest request) {
        if (!request.isCoherent()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Quy tắc theo số tiền cố định phải có ngưỡng (thresholdAmount)");
        }
    }

    private void requireNameFree(String name, Long selfId) {
        ruleRepository.findByNameIgnoreCase(name.trim()).ifPresent(existing -> {
            if (!existing.getId().equals(selfId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Đã có quy tắc tên này");
            }
        });
    }
}
