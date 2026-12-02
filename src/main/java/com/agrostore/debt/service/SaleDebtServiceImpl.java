package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.api.dto.CreditCheckResponse;
import com.agrostore.debt.domain.DebtBalanceAssembler;
import com.agrostore.debt.domain.DebtBalanceAssembler.DebtProjection;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.exception.CreditOverrideReasonRequiredException;
import com.agrostore.debt.exception.CustomerRequiredForCreditException;
import com.agrostore.debt.exception.InvalidPaymentAmountException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.persistence.PaymentMethod;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.inventory.persistence.SaleTransaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * DEBT-01 / DEBT-05. Keeps every debt rule out of the inventory sale service: store credit
 * first (D17), then cash, then debt, with the customer locked after the product locks (D12).
 */
@Service
public class SaleDebtServiceImpl implements ISaleDebtService {

    private static final Logger log = LoggerFactory.getLogger(SaleDebtServiceImpl.class);

    private final IDebtLedgerService ledgerService;
    private final CustomerDebtRepository debtRepository;
    private final DebtBalanceAssembler assembler;
    private final Clock clock;

    public SaleDebtServiceImpl(IDebtLedgerService ledgerService,
                               CustomerDebtRepository debtRepository,
                               DebtBalanceAssembler assembler,
                               Clock clock) {
        this.ledgerService = ledgerService;
        this.debtRepository = debtRepository;
        this.assembler = assembler;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void settleSale(SaleTransaction sale, Long customerId, BigDecimal amountPaid,
                           PaymentMethod paymentMethod, LocalDate dueDate,
                           String creditOverrideReason) {
        BigDecimal total = Money.of(sale.getTotalAmount());
        PaymentMethod method = paymentMethod == null ? PaymentMethod.CASH : paymentMethod;
        LocalDate saleDate = LocalDate.now(clock);

        // D12: the product rows are already locked (ascending id) by the sale service.
        Customer customer = customerId == null ? null : ledgerService.lockCustomerForDebtWrite(customerId);

        // D17: store credit is spent by the sale, before any debt is created.
        BigDecimal prepaidApplied = customer == null
                ? Money.ZERO
                : Money.min(customer.getDebtPrepaid(), total);
        BigDecimal payable = Money.of(total.subtract(prepaidApplied));
        BigDecimal paid = amountPaid == null ? payable : Money.of(amountPaid);
        if (Money.isNegative(paid)) {
            throw new InvalidPaymentAmountException("Tiền khách đưa không thể âm");
        }
        if (paid.compareTo(payable) > 0) {
            throw InvalidPaymentAmountException.tooLarge(paid, payable);
        }
        BigDecimal debtAmount = Money.of(payable.subtract(paid));
        if (Money.isPositive(debtAmount) && customer == null) {
            throw new CustomerRequiredForCreditException(debtAmount);
        }

        LocalDate resolvedDueDate = null;
        if (Money.isPositive(debtAmount)) {
            resolvedDueDate = dueDate != null
                    ? dueDate
                    : saleDate.plusDays(customer.graceDaysForNewDebt());
            requireOverrideReasonIfOverLimit(customer, debtAmount, creditOverrideReason);
        }

        sale.settle(customer, paid, prepaidApplied, debtAmount, method, resolvedDueDate,
                creditOverrideReason);

        if (Money.isPositive(prepaidApplied)) {
            ledgerService.append(LedgerEntryCommand.prepaidApplied(customer, prepaidApplied,
                    sale.getId(), null, "Dùng tiền dư cho đơn " + sale.getTransactionRef()));
        }
        if (Money.isPositive(debtAmount)) {
            int graceGranted = graceDaysGranted(saleDate, resolvedDueDate);
            CustomerDebt debt = debtRepository.save(new CustomerDebt(customer, DebtOriginType.SALE,
                    sale, debtAmount, saleDate, resolvedDueDate, graceGranted));
            ledgerService.append(LedgerEntryCommand.saleDebt(customer, debt, debtAmount,
                    sale.getId(), null, "Bán nợ đơn " + sale.getTransactionRef()));
            log.info("sale_debt_created saleId={} customerId={} debtAmount={} dueDate={} graceDays={}",
                    sale.getId(), customer.getId(), debtAmount.toPlainString(), resolvedDueDate,
                    graceGranted);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public CreditCheckResponse creditCheck(Long customerId, BigDecimal totalAmount) {
        if (customerId == null) {
            return null;
        }
        DebtProjection projection = ledgerService.project(customerId);
        return toCreditCheck(customerId, projection, Money.of(totalAmount));
    }

    /** DEBT-05: exceeding the limit is allowed, but only with a reason (never blocked outright). */
    private void requireOverrideReasonIfOverLimit(Customer customer, BigDecimal debtAmount,
                                                  String creditOverrideReason) {
        // D5: inside a write, decide from customer_debts under lock, never from the caches.
        List<CustomerDebt> debts = debtRepository.findByCustomerIdForUpdate(customer.getId());
        DebtProjection projection = assembler.project(debts, customer.getDebtPrepaid(),
                customer.getCreditLimit(), LocalDate.now(clock));
        BigDecimal afterThisSale = Money.of(projection.balance().add(debtAmount));
        if (exceeds(projection.creditLimit(), afterThisSale)
                && (creditOverrideReason == null || creditOverrideReason.isBlank())) {
            throw new CreditOverrideReasonRequiredException(afterThisSale, projection.creditLimit());
        }
    }

    private CreditCheckResponse toCreditCheck(Long customerId, DebtProjection projection,
                                              BigDecimal total) {
        BigDecimal prepaidApplied = Money.min(projection.storeCredit(), total);
        BigDecimal afterThisSale = Money.of(projection.balance().add(total.subtract(prepaidApplied)));
        BigDecimal limit = projection.creditLimit();
        BigDecimal remainingCredit = Money.of(limit.subtract(afterThisSale));
        return new CreditCheckResponse(customerId, limit, projection.balance(), afterThisSale,
                Money.isNegative(remainingCredit) ? Money.ZERO : remainingCredit,
                exceeds(limit, afterThisSale), projection.overdueAmount(), projection.daysOverdue(),
                projection.storeCredit(), prepaidApplied);
    }

    /** A limit of zero means "no limit configured", so it never raises a warning. */
    private static boolean exceeds(BigDecimal creditLimit, BigDecimal afterThisSale) {
        return Money.isPositive(creditLimit) && afterThisSale.compareTo(creditLimit) > 0;
    }

    /** D7 / FIN-03: the free credit actually given, snapshotted on the debt. */
    private static int graceDaysGranted(LocalDate saleDate, LocalDate dueDate) {
        long days = ChronoUnit.DAYS.between(saleDate, dueDate);
        return days <= 0 ? 0 : (int) days;
    }
}
