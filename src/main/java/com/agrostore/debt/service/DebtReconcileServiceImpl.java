package com.agrostore.debt.service;

import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.debt.domain.DebtBalanceAssembler;
import com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison;
import com.agrostore.debt.config.DebtLimitsProperties;
import com.agrostore.debt.repository.CustomerDebtRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class DebtReconcileServiceImpl implements IDebtReconcileService {

    private static final Logger log = LoggerFactory.getLogger(DebtReconcileServiceImpl.class);

    private final CustomerDebtRepository debtRepository;
    private final CustomerRepository customerRepository;
    private final DebtBalanceAssembler assembler;
    private final DebtLimitsProperties limits;

    public DebtReconcileServiceImpl(CustomerDebtRepository debtRepository,
                                    CustomerRepository customerRepository,
                                    DebtBalanceAssembler assembler,
                                    DebtLimitsProperties limits) {
        this.debtRepository = debtRepository;
        this.customerRepository = customerRepository;
        this.assembler = assembler;
        this.limits = limits;
    }

    @Override
    @Transactional(readOnly = true)
    public List<BalanceComparison> findDivergences(Pageable candidates) {
        // HIGH-3 / MEDIUM-6: one bounded, ordered page of candidates — a customer can diverge
        // in either direction (debts with no cache, or a cache with no debts), so both are in
        // the one query. The page size is clamped server-side: the work per candidate is two
        // queries, and this is an admin report, not a screen to poll.
        int size = Math.min(candidates.isPaged() ? candidates.getPageSize() : limits.maxReconcileRows(),
                limits.maxReconcileRows());
        int page = candidates.isPaged() ? candidates.getPageNumber() : 0;
        List<Long> ids = debtRepository.findReconcileCandidates(PageRequest.of(page, size));

        List<BalanceComparison> divergences = new ArrayList<>();
        for (Long customerId : ids) {
            BalanceComparison comparison = compareCustomer(customerId);
            if (comparison.diverged()) {
                log.warn("debt_reconcile_divergence customerId={} problems={}",
                        customerId, comparison.problems());
                divergences.add(comparison);
            }
        }
        return List.copyOf(divergences);
    }

    @Override
    @Transactional(readOnly = true)
    public long countCandidates() {
        return debtRepository.countReconcileCandidates();
    }

    @Override
    @Transactional(readOnly = true)
    public BalanceComparison compareCustomer(Long customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        return assembler.compare(customerId, customer.getDebtPrincipal(), customer.getDebtInterest(),
                customer.getDebtPrepaid(), debtRepository.findByCustomerIdOrderByIdAsc(customerId));
    }
}
