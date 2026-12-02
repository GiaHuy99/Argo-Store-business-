package com.agrostore.debt.domain;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtOriginType;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Builders for the pure-domain tests. The entities keep their ids private and have no
 * setters (D4), so the id — which FIFO ordering and the allocation rows need — is injected
 * reflectively here rather than by widening production code.
 */
final class DebtFixtures {

    private DebtFixtures() {
    }

    static Customer customer(String graceDays, String monthlyRatePercent) {
        return new Customer("Test", "0900000000", null, new BigDecimal("100000000"),
                new BigDecimal(monthlyRatePercent), Integer.valueOf(graceDays), null, Boolean.TRUE);
    }

    /** An OPEN debt with the given id, principal and due date; no interest accrued yet. */
    static CustomerDebt debt(long id, String principal, LocalDate dueDate) {
        return debt(id, principal, dueDate, dueDate, 0);
    }

    static CustomerDebt debt(long id, String principal, LocalDate openedOn, LocalDate dueDate,
                             int graceDaysGranted) {
        CustomerDebt debt = new CustomerDebt(customer("0", "2"), DebtOriginType.SALE, null,
                new BigDecimal(principal), openedOn, dueDate, graceDaysGranted);
        setId(debt, id);
        return debt;
    }

    /** An OPEN debt carrying both an interest remainder and a principal remainder. */
    static CustomerDebt debtWithInterest(long id, String principal, String interest, LocalDate dueDate) {
        CustomerDebt debt = debt(id, principal, dueDate);
        debt.accrueInterest(new BigDecimal(interest), dueDate);
        return debt;
    }

    static void setId(CustomerDebt debt, long id) {
        try {
            Field field = CustomerDebt.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(debt, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not set CustomerDebt.id in a test fixture", e);
        }
    }

    static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
