package com.agrostore.debt.service;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * HIGH-S4: who performed a money event.
 *
 * <p>The ledger's whole premise is that money can only be corrected, never deleted, so that
 * the ledger is evidence. Evidence without an actor cannot answer the only question an
 * investigation asks, so every write path resolves the actor here and stores it on the row.
 *
 * <p>Normally the actor is the authenticated principal of the request. Two writers have no
 * request context — the nightly accrual job (D13) and the demo seeder — and they name
 * themselves explicitly through {@link #callAs(String, Supplier)}; anything else that reaches
 * a write path without a principal is recorded as {@value #SYSTEM} rather than as nobody.
 */
@Component
public class CurrentActor {

    public static final String SYSTEM = "system";
    public static final String ACCRUAL_JOB = "system:accrual";
    public static final String DEMO_SEEDER = "system:demo";

    /** customer_debt_ledger.created_by is VARCHAR(50). */
    private static final int MAX_LENGTH = 50;
    private static final String ANONYMOUS = "anonymousUser";

    private static final ThreadLocal<String> OVERRIDE = new ThreadLocal<>();

    /** The actor to stamp on a row written now. Never {@code null}, never blank. */
    public String name() {
        String override = OVERRIDE.get();
        if (override != null) {
            return override;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return SYSTEM;
        }
        String principal = authentication.getName();
        if (principal == null || principal.isBlank() || ANONYMOUS.equals(principal)) {
            return SYSTEM;
        }
        return principal.length() > MAX_LENGTH ? principal.substring(0, MAX_LENGTH) : principal;
    }

    /**
     * Runs {@code work} with a fixed actor, for the writers that have no request context.
     * Nested calls restore the outer actor, so a job that calls a job stays attributable.
     */
    public <T> T callAs(String actor, Supplier<T> work) {
        String previous = OVERRIDE.get();
        OVERRIDE.set(actor);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                OVERRIDE.remove();
            } else {
                OVERRIDE.set(previous);
            }
        }
    }

    public void runAs(String actor, Runnable work) {
        callAs(actor, () -> {
            work.run();
            return null;
        });
    }
}
