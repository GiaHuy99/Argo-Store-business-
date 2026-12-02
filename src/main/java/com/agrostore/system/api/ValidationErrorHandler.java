package com.agrostore.system.api;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bean-validation failures: Spring's own RFC 9457 ProblemDetail, plus the per-field {@code errors}
 * map the UI needs ({@code frontend/src/lib/api/errors.ts} reads {@code body.errors}).
 *
 * <p>Why a separate advice with an explicit order: {@code spring.mvc.problemdetails.enabled=true}
 * registers Spring's {@code ProblemDetailsExceptionHandler} at {@code @Order(0)}, which beats the
 * unordered {@link GlobalExceptionHandler}. That made the field map unreachable — every
 * {@code @Valid} rejection answered a bare {@code {type, title, status, detail, instance}} and no
 * form could show a message next to the offending field. Ordering this advice ahead of Spring's
 * restores the map for validation errors only; every other error type Spring handles keeps its
 * standard ProblemDetail, and the domain {@code *BusinessException} handlers in
 * {@link GlobalExceptionHandler} are untouched.
 *
 * <p>Deliberately <em>additive</em>: the body is the one Spring would have sent ({@code detail}
 * stays {@code "Invalid request content."}), with {@code errors} and {@code timestamp} added. No
 * existing client or contract test sees a different value for a member it already relied on.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ValidationErrorHandler {

    private static final String FALLBACK_MESSAGE = "Không hợp lệ";

    /**
     * {@code @Valid @RequestBody} rejections. {@link MethodArgumentNotValidException} is an
     * {@code ErrorResponse}, so {@code getBody()} is exactly the ProblemDetail Spring's own
     * handler would have produced — we return that, with the field map attached.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleBodyValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fieldError.getField(), messageOf(fieldError.getDefaultMessage()));
        }
        for (var globalError : ex.getBindingResult().getGlobalErrors()) {
            errors.putIfAbsent(globalError.getObjectName(), messageOf(globalError.getDefaultMessage()));
        }
        return withErrors(ex.getBody(), errors);
    }

    /**
     * {@code @Validated} rejections on method parameters (request params, path variables), which
     * Spring's ProblemDetails handler does not cover at all — these used to surface as a 500.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleParameterValidation(ConstraintViolationException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            errors.putIfAbsent(lastPathNode(violation), messageOf(violation.getMessage()));
        }
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setDetail("Invalid request content.");
        return withErrors(problem, errors);
    }

    private static ProblemDetail withErrors(ProblemDetail problem, Map<String, String> errors) {
        problem.setProperty("timestamp", LocalDateTime.now().toString());
        problem.setProperty("errors", errors);
        return problem;
    }

    /** {@code monthsAhead} out of {@code harvestSoon.monthsAhead} — the name the form knows. */
    private static String lastPathNode(ConstraintViolation<?> violation) {
        String path = violation.getPropertyPath().toString();
        int lastDot = path.lastIndexOf('.');
        return lastDot >= 0 && lastDot < path.length() - 1 ? path.substring(lastDot + 1) : path;
    }

    private static String messageOf(String defaultMessage) {
        return defaultMessage != null ? defaultMessage : FALLBACK_MESSAGE;
    }
}
