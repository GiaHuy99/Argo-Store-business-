package com.agrostore.system.api;

import com.agrostore.auth.exception.RefreshTokenExpiredException;
import com.agrostore.debt.exception.DebtBusinessException;
import com.agrostore.expenses.exception.ExpensesBusinessException;
import com.agrostore.inventory.exception.InventoryBusinessException;
import com.agrostore.reports.exception.ReportsBusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String LOGIN_RATE_LIMIT_MESSAGE = "Login rate limit exceeded";

    private final Duration loginLimitRefreshPeriod;

    public GlobalExceptionHandler(
            @Value("${resilience4j.ratelimiter.instances.login.limit-refresh-period:1s}") Duration loginLimitRefreshPeriod) {
        this.loginLimitRefreshPeriod = loginLimitRefreshPeriod;
    }

    @ExceptionHandler(RequestNotPermitted.class)
    public ResponseEntity<Map<String, Object>> handleRateLimit(RequestNotPermitted ex) {
        long retryAfterSeconds = Math.max(1, loginLimitRefreshPeriod.toSeconds());
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", HttpStatus.TOO_MANY_REQUESTS.value());
        body.put("error", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase());
        body.put("message", LOGIN_RATE_LIMIT_MESSAGE);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds))
                .body(body);
    }

    @ExceptionHandler(RefreshTokenExpiredException.class)
    public ResponseEntity<Map<String, Object>> handleRefreshTokenExpired(RefreshTokenExpiredException ex) {
        return buildError(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    /**
     * INV-06 business errors (D9): {timestamp, status, error, message, code[, detail]}.
     * Codes: INSUFFICIENT_STOCK, INVALID_QUANTITY, PIECE_NOT_PARTIAL, PRICE_NOT_CONFIGURED,
     * UNIT_HAS_SEALED_STOCK, IDEMPOTENCY_KEY_MISSING, IDEMPOTENCY_KEY_REUSED, INVALID_RETURN, INVENTORY_INVARIANT.
     */
    @ExceptionHandler(InventoryBusinessException.class)
    public ResponseEntity<Map<String, Object>> handleInventoryBusiness(InventoryBusinessException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatus());
        if (status.is5xxServerError()) {
            LOG.error("Inventory invariant violated: {}", ex.getMessage(), ex);
        }
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", status.is5xxServerError() ? "Internal inventory error" : ex.getMessage());
        body.put("code", ex.getCode());
        if (ex.getDetail() != null) {
            body.put("detail", ex.getDetail());
        }
        return ResponseEntity.status(status).body(body);
    }

    /**
     * DEBT-01…13 business errors (contracts §F), same body as the inventory ones.
     * Codes: INVALID_PAYMENT_AMOUNT, CUSTOMER_REQUIRED_FOR_CREDIT, CREDIT_OVERRIDE_REASON_REQUIRED,
     * PAYMENT_EXCEEDS_DEBT, DEBT_NOT_FOUND, PAYMENT_NOT_FOUND, PAYMENT_ALREADY_REVERSED,
     * CANNOT_REVERSE_REVERSAL, PREPAID_ALREADY_CONSUMED, DEBT_LEDGER_INVARIANT, REASON_REQUIRED,
     * WRITE_OFF_EXCEEDS_REMAINDER, WAIVER_CONFIRMATION_REQUIRED, INVALID_WAIVER, WAIVER_NOT_FOUND,
     * WAIVER_ALREADY_REVOKED.
     */
    @ExceptionHandler(DebtBusinessException.class)
    public ResponseEntity<Map<String, Object>> handleDebtBusiness(DebtBusinessException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatus());
        if (status.is5xxServerError()) {
            LOG.error("Debt ledger invariant violated: {}", ex.getMessage(), ex);
        }
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", status.is5xxServerError() ? "Internal debt error" : ex.getMessage());
        body.put("code", ex.getCode());
        if (ex.getDetail() != null) {
            body.put("detail", ex.getDetail());
        }
        return ResponseEntity.status(status).body(body);
    }

    @ExceptionHandler(ReportsBusinessException.class)
    public ResponseEntity<Map<String, Object>> handleReportsBusiness(ReportsBusinessException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatus());
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", ex.getMessage());
        body.put("code", ex.getCode());
        if (ex.getDetail() != null) {
            body.put("detail", ex.getDetail());
        }
        return ResponseEntity.status(status).body(body);
    }

    @ExceptionHandler(ExpensesBusinessException.class)
    public ResponseEntity<Map<String, Object>> handleExpensesBusiness(ExpensesBusinessException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatus());
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", ex.getMessage());
        body.put("code", ex.getCode());
        if (ex.getDetail() != null) {
            body.put("detail", ex.getDetail());
        }
        return ResponseEntity.status(status).body(body);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException ex) {
        Map<String, Object> body = Map.of(
                "status", ex.getStatusCode().value(),
                "message", safeMessage(ex)
        );
        return ResponseEntity.status(ex.getStatusCode()).body(body);
    }

    private ResponseEntity<Map<String, Object>> buildError(HttpStatus status, String message) {
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        return ResponseEntity.status(status).body(body);
    }

    private String safeMessage(ResponseStatusException ex) {
        int status = ex.getStatusCode().value();
        if (status == 401) return "Invalid credentials or session expired";
        if (status == 403) return "Access denied";
        if (status == 404) return "Resource not found";
        return ex.getReason() != null ? ex.getReason() : ex.getMessage();
    }
}
