package com.agrostore.notification.repository;

import com.agrostore.notification.persistence.DebtAlertState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface DebtAlertStateRepository extends JpaRepository<DebtAlertState, Long> {

    Optional<DebtAlertState> findByRuleIdAndCustomerId(Long ruleId, Long customerId);

    /** Re-arms a rule for everyone: used when its thresholds change or it is switched off. */
    void deleteByRuleId(Long ruleId);

    List<DebtAlertState> findByCustomerId(Long customerId);

    /**
     * What the 07:00 digest reports: every crossing since the last run. Both sides are fetched
     * because the digest prints the customer's name and the rule's name, and a lazy load per
     * row would be one query per alert.
     */
    @Query("""
            SELECT s FROM DebtAlertState s
            JOIN FETCH s.customer
            JOIN FETCH s.rule
            WHERE s.reportedInDigest = false
            ORDER BY s.triggeredBalance DESC, s.id ASC
            """)
    List<DebtAlertState> findPendingDigest();
}
