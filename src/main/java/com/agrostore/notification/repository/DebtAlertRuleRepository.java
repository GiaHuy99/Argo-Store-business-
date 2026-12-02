package com.agrostore.notification.repository;

import com.agrostore.notification.persistence.DebtAlertRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DebtAlertRuleRepository extends JpaRepository<DebtAlertRule, Long> {

    /** The only set the evaluator ever loads: a disabled rule costs nothing at sale time. */
    List<DebtAlertRule> findByEnabledTrueOrderByIdAsc();

    List<DebtAlertRule> findAllByOrderByIdAsc();

    Optional<DebtAlertRule> findByNameIgnoreCase(String name);
}
