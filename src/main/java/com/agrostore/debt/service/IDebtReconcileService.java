package com.agrostore.debt.service;

import com.agrostore.debt.domain.DebtBalanceAssembler.BalanceComparison;

import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * D5 / DEBT-02: compares the {@code customers} balance caches with the live projection of
 * {@code customer_debts}. Strictly read-only — it reports divergence and <em>never</em>
 * repairs silently, because a cache that drifted means a write path is broken and quietly
 * overwriting the evidence would hide the bug.
 */
public interface IDebtReconcileService {

    /**
     * The customers of one page of candidates whose caches disagree with their debts, or who
     * break a D6 invariant.
     *
     * <p>HIGH-3: paged rather than "every customer with debt". The run costs two queries per
     * candidate, so an unpaged call grew with the book and the response was unbounded; a page
     * is bounded and, unlike a silent cap, walking the pages still covers everyone.
     */
    List<BalanceComparison> findDivergences(Pageable candidates);

    /**
     * How many candidates the report has to walk in total, so the caller can page through all
     * of them. It counts candidates, not divergences — a page may legitimately report none.
     */
    long countCandidates();

    /** One customer, divergent or not. */
    BalanceComparison compareCustomer(Long customerId);
}
