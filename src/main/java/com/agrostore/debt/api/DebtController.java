package com.agrostore.debt.api;

import com.agrostore.debt.api.dto.CreateInterestWaiverRequest;
import com.agrostore.debt.api.dto.CustomerDebtListResponse;
import com.agrostore.debt.api.dto.DebtLookupResponse;
import com.agrostore.debt.api.dto.DebtReconcileResponse;
import com.agrostore.debt.api.dto.DebtRowResponse;
import com.agrostore.debt.api.dto.InterestWaiverResponse;
import com.agrostore.debt.api.dto.OverdueCustomerResponse;
import com.agrostore.debt.api.dto.RevokeWaiverRequest;
import com.agrostore.debt.service.DebtListSort;
import com.agrostore.debt.service.DebtListStatus;
import com.agrostore.debt.service.DebtRowSort;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.service.IDebtQueryService;
import com.agrostore.debt.service.IDebtReconcileService;
import com.agrostore.debt.service.IInterestWaiverService;
import com.agrostore.inventory.api.IdempotentPost;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.system.api.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * DEBT-04 lookup, DEBT-11 overdue list, DEBT-13 interest waivers and the D5 reconcile
 * report — contracts §F, {@code /api/v1/debt}.
 */
@RestController
@RequestMapping("/api/v1/debt")
@Validated
// CRITICAL-S1: isAuthenticated() is the floor, not the rule. Reading a balance is a clerk's
// job; forgiving interest for a whole book and reading the integrity report are not, so the
// destructive and reconnaissance endpoints carry their own role below.
@PreAuthorize("isAuthenticated()")
public class DebtController {

    /** §F: "≤ 10 results". The cap is the contract, not a page size the caller may raise. */
    private static final int LOOKUP_LIMIT = 10;

    /** The per-debt list's page-size ceiling; a caller may not raise it. */
    private static final int MAX_PAGE_SIZE = 100;

    private final IDebtQueryService queryService;
    private final IInterestWaiverService waiverService;
    private final IDebtReconcileService reconcileService;
    private final IdempotencyService idempotencyService;

    public DebtController(IDebtQueryService queryService,
                          IInterestWaiverService waiverService,
                          IDebtReconcileService reconcileService,
                          IdempotencyService idempotencyService) {
        this.queryService = queryService;
        this.waiverService = waiverService;
        this.reconcileService = reconcileService;
        this.idempotencyService = idempotencyService;
    }

    /**
     * The store-wide debt list. Any authenticated user, like the other read endpoints here:
     * seeing who owes what is a clerk's job.
     *
     * <p>{@code sort} and {@code status} are closed sets resolved here, so no caller text ever
     * reaches a query. An unknown value is a 400 rather than a silently ignored parameter or a
     * string spliced into an ORDER BY clause.
     */
    @GetMapping
    public ResponseEntity<PageResponse<CustomerDebtListResponse>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "") @Size(max = 200) String q,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(required = false) BigDecimal minBalance,
            @RequestParam(defaultValue = "balance") String sort) {
        if (minBalance != null && minBalance.signum() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "minBalance kh\u00f4ng \u0111\u01b0\u1ee3c \u00e2m");
        }
        return ResponseEntity.ok(PageResponse.from(queryService.debtList(
                q, parseStatus(status), minBalance, parseSort(sort),
                PageRequest.of(page, size))));
    }

    /**
     * The store-wide per-debt list: every individual {@code customer_debts} row, not one
     * aggregated row per customer. {@code status} defaults to {@code ALL}, so settled and
     * written-off debts are part of the answer — that is what separates this view from
     * {@link #list}. Any authenticated user, like the other debt reads here.
     *
     * <p>{@code sort} and {@code status} are closed sets resolved here; an unknown value is a
     * 400 rather than a silently ignored parameter.
     */
    @GetMapping("/debts")
    public ResponseEntity<PageResponse<DebtRowResponse>> debts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Long customerId,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "") @Size(max = 200) String q,
            @RequestParam(defaultValue = "false") boolean overdueOnly,
            @RequestParam(defaultValue = "dueDate") String sort) {
        // Parameter Bean Validation answers 500 in this project (no ConstraintViolationException
        // handler), so the 400 contract for page/size is enforced here like sort and status.
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page kh\u00f4ng \u0111\u01b0\u1ee3c \u00e2m");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "size ph\u1ea3i t\u1eeb 1 \u0111\u1ebfn " + MAX_PAGE_SIZE);
        }
        return ResponseEntity.ok(PageResponse.from(queryService.debtRows(
                q, customerId, parseRowStatus(status), overdueOnly, parseRowSort(sort),
                PageRequest.of(page, size))));
    }

    /** {@code ALL} (the default) means "no status filter" — settled rows included. */
    private static DebtStatus parseRowStatus(String status) {
        if (status == null || status.isBlank() || "ALL".equals(status)) {
            return null;
        }
        try {
            return DebtStatus.valueOf(status);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "status ph\u1ea3i l\u00e0 ALL, OPEN, SETTLED ho\u1eb7c WRITTEN_OFF");
        }
    }

    private static DebtRowSort parseRowSort(String sort) {
        try {
            return DebtRowSort.from(sort);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "sort ph\u1ea3i l\u00e0 " + DebtRowSort.PATTERN.replace('|', '/'));
        }
    }

    private static DebtListStatus parseStatus(String status) {
        try {
            return DebtListStatus.valueOf(status);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "status ph\u1ea3i l\u00e0 ALL, OVERDUE, CURRENT ho\u1eb7c WITH_CREDIT");
        }
    }

    private static DebtListSort parseSort(String sort) {
        try {
            return DebtListSort.from(sort);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "sort ph\u1ea3i l\u00e0 " + DebtListSort.PATTERN.replace('|', '/'));
        }
    }

    @GetMapping("/lookup")
    public ResponseEntity<List<DebtLookupResponse>> lookup(
            @RequestParam(defaultValue = "") @Size(max = 200) String q) {
        return ResponseEntity.ok(queryService.lookup(q, LOOKUP_LIMIT));
    }

    @GetMapping("/overdue")
    public ResponseEntity<PageResponse<OverdueCustomerResponse>> overdue(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(200) int size,
            @RequestParam(defaultValue = "0") @Min(0) int minDaysOverdue,
            @RequestParam(defaultValue = "2") @Min(0) @Max(24) int harvestMonthsAhead) {
        return ResponseEntity.ok(PageResponse.from(queryService.overdue(
                minDaysOverdue, harvestMonthsAhead, PageRequest.of(page, size))));
    }

    /**
     * DEBT-13. CRITICAL-S1: owner or manager. {@code scope=ALL} additionally requires ADMIN —
     * that rule depends on the body, so it lives in {@code InterestWaiverServiceImpl.create},
     * the last trusted decision point.
     */
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    @PostMapping("/interest-waivers")
    public ResponseEntity<InterestWaiverResponse> createWaiver(
            @RequestHeader(value = DebtIdempotency.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateInterestWaiverRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.INTEREST_WAIVER, key,
                request, () -> waiverService.create(request, key), waiverService::findById);
    }

    @GetMapping("/interest-waivers")
    public ResponseEntity<PageResponse<InterestWaiverResponse>> listWaivers(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(200) int size,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) LocalDate activeOn) {
        return ResponseEntity.ok(PageResponse.from(
                waiverService.search(customerId, activeOn, PageRequest.of(page, size))));
    }

    @GetMapping("/interest-waivers/{id}")
    public ResponseEntity<InterestWaiverResponse> getWaiver(@PathVariable Long id) {
        return ResponseEntity.ok(waiverService.findById(id));
    }

    /**
     * Forward-only (D19), and already safe to replay: a second revoke answers 422
     * {@code WAIVER_ALREADY_REVOKED}, so no {@code Idempotency-Key} is required here.
     */
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    @PostMapping("/interest-waivers/{id}/revoke")
    public ResponseEntity<InterestWaiverResponse> revokeWaiver(
            @PathVariable Long id, @Valid @RequestBody RevokeWaiverRequest request) {
        return ResponseEntity.ok(waiverService.revoke(id, request));
    }

    /**
     * D5: read-only. A divergence is reported, never repaired.
     *
     * <p>CRITICAL-S1 / MEDIUM-S9: owner only. This is a complete map of where the accounting is
     * broken — the reconnaissance an attacker wants before tampering and the report they want
     * to watch afterwards.
     *
     * <p>HIGH-3: paged over the candidate customers (two queries each), never the whole book
     * in one response.
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/reconcile")
    public ResponseEntity<PageResponse<DebtReconcileResponse>> reconcile(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "200") @Min(1) @Max(500) int size) {
        List<DebtReconcileResponse> divergences =
                reconcileService.findDivergences(PageRequest.of(page, size))
                        .stream()
                        .map(DebtReconcileResponse::from)
                        .toList();
        // The paging metadata describes the CANDIDATE scan, not the divergences: a divergence is
        // only known after comparing a candidate, so `content` may be empty on a page that still
        // has successors. `totalElements` therefore counts candidates — the caller walks every
        // page to cover the book, which is exactly what the report is for.
        long totalCandidates = reconcileService.countCandidates();
        int totalPages = size == 0 ? 0 : (int) ((totalCandidates + size - 1) / size);
        return ResponseEntity.ok(
                new PageResponse<>(divergences, page, size, totalCandidates, totalPages));
    }
}
