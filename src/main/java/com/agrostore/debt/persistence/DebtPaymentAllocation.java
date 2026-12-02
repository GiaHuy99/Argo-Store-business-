package com.agrostore.debt.persistence;

import com.agrostore.debt.domain.Money;
import com.agrostore.debt.exception.DebtLedgerInvariantException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * What one payment did to one debt — the basis of reversal (D11). Immutable once written:
 * a reversal replays these amounts, it never recomputes them.
 */
@Entity
@Table(name = "debt_payment_allocations")
public class DebtPaymentAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false)
    private DebtPayment payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "debt_id", nullable = false, updatable = false)
    private CustomerDebt debt;

    @Column(name = "interest_paid", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal interestPaid = Money.ZERO;

    @Column(name = "principal_paid", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal principalPaid = Money.ZERO;

    protected DebtPaymentAllocation() {
    }

    public DebtPaymentAllocation(DebtPayment payment, CustomerDebt debt,
                                 BigDecimal interestPaid, BigDecimal principalPaid) {
        this.payment = payment;
        this.debt = debt;
        this.interestPaid = Money.of(interestPaid);
        this.principalPaid = Money.of(principalPaid);
        if (!Money.isPositive(Money.of(this.interestPaid.add(this.principalPaid)))) {
            throw new DebtLedgerInvariantException(
                    "An allocation row must move money: debtId=" + (debt == null ? null : debt.getId()));
        }
    }

    public Long getId() {
        return id;
    }

    public DebtPayment getPayment() {
        return payment;
    }

    public CustomerDebt getDebt() {
        return debt;
    }

    public BigDecimal getInterestPaid() {
        return interestPaid;
    }

    public BigDecimal getPrincipalPaid() {
        return principalPaid;
    }
}
