package com.agrostore.customers.repository;

import com.agrostore.customers.persistence.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /**
     * Everyone who currently owes something, net of store credit — the candidate set for the
     * NOTIF "nợ vượt ngưỡng" page, which compares each of them against the enabled rules.
     *
     * <p>Returns the rows, not ids: the page needs the name, phone, limit and balance caches
     * anyway, and fetching them one id at a time would be a query per customer.
     */
    @Query("""
            SELECT c FROM Customer c
            WHERE (c.debtPrincipal + c.debtInterest - c.debtPrepaid) > 0
            ORDER BY (c.debtPrincipal + c.debtInterest - c.debtPrepaid) DESC, c.id ASC
            """)
    List<Customer> findWithOutstandingDebt(Pageable pageable);

    @Query("SELECT c FROM Customer c WHERE " +
           "LOWER(c.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "c.phone LIKE CONCAT('%', :search, '%')")
    Page<Customer> searchByNameOrPhone(@Param("search") String search, Pageable pageable);

    /**
     * MEDIUM-S7: the same search with the LIKE metacharacters of the caller's query already
     * escaped by the caller and an {@code ESCAPE '!'} clause to honour it, so {@code ?q=%} is a
     * literal percent sign rather than "every customer in the book". The phone match is
     * anchored at the start so it can use the index instead of forcing a full scan.
     *
     * <p>{@code !} is the escape character rather than {@code \} because MySQL would eat a
     * backslash inside the generated SQL literal.
     *
     * @param namePattern  the escaped term wrapped in {@code %…%}, lower-cased by the query
     * @param phonePrefix  the escaped term followed by {@code %}
     */
    @Query("SELECT c FROM Customer c WHERE " +
           "LOWER(c.fullName) LIKE LOWER(:namePattern) ESCAPE '!' OR " +
           "c.phone LIKE :phonePrefix ESCAPE '!'")
    Page<Customer> searchByNameOrPhoneEscaped(@Param("namePattern") String namePattern,
                                              @Param("phonePrefix") String phonePrefix,
                                              Pageable pageable);
}
