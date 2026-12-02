package com.agrostore.reports.api;

import com.agrostore.reports.api.dto.CategoryProfitRow;
import com.agrostore.reports.api.dto.CustomerProfitRow;
import com.agrostore.reports.api.dto.ProductProfitRow;
import com.agrostore.reports.api.dto.ProfitSummaryResponse;
import com.agrostore.reports.api.dto.SeasonProfitResponse;
import com.agrostore.reports.service.IProfitReportService;
import com.agrostore.system.api.PageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Profit reports (TRD §6.3). FIN-09 as relaxed by the owner: these endpoints — and only these —
 * are restricted to {@code ADMIN}/{@code MANAGER} (D-F8). Existing cost/margin DTOs and screens
 * are untouched.
 */
@RestController
@RequestMapping("/api/v1/reports/profit")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
public class ProfitReportController {

    private static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_PARAM_LENGTH = 50;

    private final IProfitReportService service;

    public ProfitReportController(IProfitReportService service) {
        this.service = service;
    }

    /** Both parameters are optional; omitting them reports the current calendar month (D-F4). */
    @GetMapping("/summary")
    public ResponseEntity<ProfitSummaryResponse> summary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.profitSummary(from, to));
    }

    /**
     * FIN-08 by product. Accrued <b>trading</b> margin: no interest (it cannot be attributed to a
     * product) and no realized column (D-F5's ratio is per sale, not per line) — the screen header
     * must say so. Negative-margin rows are returned like any other; nothing is filtered out.
     *
     * @param categoryId {@code products.category} to restrict to; blank ⇒ every category. The
     *                   schema has no category table, so the category <em>is</em> its id.
     * @param sort       {@code field,asc|desc}, default {@code margin,desc}
     */
    @GetMapping("/by-product")
    public ResponseEntity<PageResponse<ProductProfitRow>> byProduct(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "") String categoryId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "margin,desc") String sort) {
        checkPaging(page, size);
        checkLength(categoryId, "categoryId");
        checkLength(sort, "sort");
        return ResponseEntity.ok(service.byProduct(from, to, categoryId, page, size, sort));
    }

    /** FIN-08 by category. Flat list, no paging — a store has few categories (§6.3). */
    @GetMapping("/by-category")
    public ResponseEntity<List<CategoryProfitRow>> byCategory(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.byCategory(from, to));
    }

    /** FIN-08 by customer: goods margin + interest actually paid, beside their current debt. */
    @GetMapping("/by-customer")
    public ResponseEntity<PageResponse<CustomerProfitRow>> byCustomer(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "totalContribution,desc") String sort) {
        checkPaging(page, size);
        checkLength(sort, "sort");
        return ResponseEntity.ok(service.byCustomer(from, to, page, size, sort));
    }

    /**
     * FIN-07 crop season. There is no {@code from}/{@code to} here on purpose: the period is
     * derived from the customer's {@code customer_crops} rows read in {@code year}, which defaults
     * to the current year from the injected {@code Clock} (owner decision 4). The derived span is
     * validated exactly like a hand-typed one, so a customer whose crops straddle more than
     * {@code max-range-days} gets 400 {@code REPORT_QUERY_TOO_BROAD}.
     */
    @GetMapping("/by-season")
    public ResponseEntity<SeasonProfitResponse> bySeason(
            @RequestParam long customerId,
            @RequestParam(required = false) Integer year) {
        if (customerId < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "customerId không hợp lệ");
        }
        if (year != null && (year < 2000 || year > 2100)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "year phải từ 2000 đến 2100");
        }
        return ResponseEntity.ok(service.bySeason(customerId, year));
    }

    /**
     * Parameter Bean Validation answers 500 in this project (there is no
     * {@code ConstraintViolationException} handler), so the 400 contract is enforced here by hand,
     * exactly as {@code DebtController} does. {@code categoryId} and {@code sort} used to carry
     * {@code @Size(max = 50)} and therefore answered 500 on an over-long value — see
     * {@link #checkLength}; the security review of 2026-11-27 flagged that inconsistency.
     */
    private static void checkPaging(int page, int size) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page không được âm");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "size phải từ 1 đến " + MAX_PAGE_SIZE);
        }
    }

    /**
     * Bounds a free-text query parameter. The value is never concatenated into SQL — {@code sort}
     * is resolved through a comparator whitelist and {@code categoryId} is a bound parameter — so
     * this is a contract guard, not an injection defence.
     */
    private static void checkLength(String value, String name) {
        if (value != null && value.length() > MAX_PARAM_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    name + " không được dài hơn " + MAX_PARAM_LENGTH + " ký tự");
        }
    }
}
