package com.agrostore.reports.service;

import com.agrostore.reports.api.dto.CategoryProfitRow;
import com.agrostore.reports.api.dto.CustomerProfitRow;
import com.agrostore.reports.api.dto.ProductProfitRow;
import com.agrostore.reports.api.dto.ProfitSummaryResponse;
import com.agrostore.reports.api.dto.SeasonProfitResponse;
import com.agrostore.system.api.PageResponse;

import java.time.LocalDate;
import java.util.List;

/** Read-only profit reporting (FIN-01…09). Nothing in this module writes. */
public interface IProfitReportService {

    /**
     * Accrued profit, interest and losses for the period.
     *
     * @param from inclusive start; {@code null} ⇒ first day of the current month (injected clock)
     * @param to   inclusive end; {@code null} ⇒ end of the current month, or today when
     *             {@code from} was given
     */
    ProfitSummaryResponse profitSummary(LocalDate from, LocalDate to);

    /**
     * FIN-08 dimension 2, per product. Accrued trading margin only — there is no interest field
     * and no realized column here (see {@link ProductProfitRow}). Rows with a negative margin and
     * rows that are pure returns of an earlier period are both reported, never filtered.
     *
     * @param categoryId {@code products.category} to restrict to; {@code null} or blank ⇒ all
     * @param sort       {@code field,asc|desc}; default {@code margin,desc}
     */
    PageResponse<ProductProfitRow> byProduct(LocalDate from, LocalDate to, String categoryId,
                                             int page, int size, String sort);

    /** FIN-08 dimension 2, grouped by {@code products.category}. Flat list, no paging (§6.3). */
    List<CategoryProfitRow> byCategory(LocalDate from, LocalDate to);

    /** FIN-08 dimension 3: goods margin plus the interest the customer actually paid, next to their debt. */
    PageResponse<CustomerProfitRow> byCustomer(LocalDate from, LocalDate to,
                                               int page, int size, String sort);

    /**
     * FIN-07 crop-season view. The period is derived from {@code customer_crops} and the
     * {@code year} parameter (owner decision 4), never passed in.
     *
     * @param year {@code null} ⇒ the current year from the injected {@code Clock}
     */
    SeasonProfitResponse bySeason(long customerId, Integer year);
}
