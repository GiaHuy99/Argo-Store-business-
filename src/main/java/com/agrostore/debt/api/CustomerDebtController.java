package com.agrostore.debt.api;

import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.DebtLedgerEntryResponse;
import com.agrostore.debt.api.dto.DebtStatementResponse;
import com.agrostore.debt.api.dto.DebtSummaryResponse;
import com.agrostore.debt.api.dto.DebtWriteOffResponse;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.api.dto.WriteOffRequest;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.service.DebtIdempotencyBody;
import com.agrostore.debt.service.IDebtQueryService;
import com.agrostore.debt.service.IDebtWriteOffService;
import com.agrostore.debt.service.IOpeningBalanceService;
import com.agrostore.inventory.api.IdempotentPost;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.system.api.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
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

import java.time.LocalDate;
import java.util.List;

/**
 * One customer's debt: DEBT-04 summary, DEBT-02 ledger, the per-debt list, the DEBT-10
 * statement, DEBT-09 opening balance and DEBT-12 write-off — contracts §F,
 * {@code /api/v1/customers/{customerId}/debt*}.
 *
 * <p>Separate from {@code CustomerController} on purpose: the debt module owns these paths
 * and the customer module must not depend on it.
 */
@RestController
@RequestMapping("/api/v1/customers/{customerId}")
@Validated
@PreAuthorize("isAuthenticated()")
public class CustomerDebtController {

    private final IDebtQueryService queryService;
    private final IOpeningBalanceService openingBalanceService;
    private final IDebtWriteOffService writeOffService;
    private final IdempotencyService idempotencyService;

    public CustomerDebtController(IDebtQueryService queryService,
                                  IOpeningBalanceService openingBalanceService,
                                  IDebtWriteOffService writeOffService,
                                  IdempotencyService idempotencyService) {
        this.queryService = queryService;
        this.openingBalanceService = openingBalanceService;
        this.writeOffService = writeOffService;
        this.idempotencyService = idempotencyService;
    }

    /** DEBT-04. A customer with store credit and no debt answers {@code balance = 0} (D6). */
    @GetMapping("/debt")
    public ResponseEntity<DebtSummaryResponse> summary(@PathVariable Long customerId) {
        return ResponseEntity.ok(queryService.summary(customerId));
    }

    @GetMapping("/debt/ledger")
    public ResponseEntity<PageResponse<DebtLedgerEntryResponse>> ledger(
            @PathVariable Long customerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(200) int size,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) DebtEntryType type) {
        return ResponseEntity.ok(PageResponse.from(queryService.ledger(
                customerId, from, to, type, PageRequest.of(page, size))));
    }

    /** FIFO order: the order the next payment will hit these debts (D10). */
    @GetMapping("/debts")
    public ResponseEntity<List<CustomerDebtResponse>> debts(
            @PathVariable Long customerId,
            @RequestParam(required = false) DebtStatus status) {
        return ResponseEntity.ok(queryService.debts(customerId, status));
    }

    @GetMapping("/debt/statement")
    public ResponseEntity<DebtStatementResponse> statement(
            @PathVariable Long customerId,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        return ResponseEntity.ok(queryService.statement(customerId, from, to));
    }

    /**
     * DEBT-09: the interest clock starts at {@code openedOn}, not today.
     *
     * <p>CRITICAL-S1: an opening balance invents debt the system has no document for, so it is
     * owner or manager, not every authenticated clerk.
     */
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    @PostMapping("/debt/opening-balance")
    public ResponseEntity<CustomerDebtResponse> openingBalance(
            @PathVariable Long customerId,
            @RequestHeader(value = DebtIdempotency.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody OpeningBalanceRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.OPENING_BALANCE, key,
                new DebtIdempotencyBody.OpeningBalance(customerId, request),
                () -> openingBalanceService.create(customerId, request, key),
                openingBalanceService::findById);
    }

    /**
     * DEBT-12: the only path that removes money owed without money arriving. Reason mandatory.
     *
     * <p>CRITICAL-S1: owner only. A counter clerk must not be able to forgive principal, and
     * the ledger is append-only (D4) — a write-off can only be offset, never undone.
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/debt/write-off")
    public ResponseEntity<DebtWriteOffResponse> writeOff(
            @PathVariable Long customerId,
            @RequestHeader(value = DebtIdempotency.HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody WriteOffRequest request) {
        String key = IdempotencyService.requireKey(idempotencyKey);
        return IdempotentPost.run(idempotencyService, IdempotentEndpoint.DEBT_WRITE_OFF, key,
                new DebtIdempotencyBody.WriteOff(customerId, request),
                () -> writeOffService.writeOff(customerId, request, key),
                writeOffService::findByLedgerEntryId);
    }
}
