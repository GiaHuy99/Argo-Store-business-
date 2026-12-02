package com.agrostore.auth.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;

/**
 * The 429 both rate-limit filters answer with, in one place: status 429, {@code Retry-After},
 * and the {@code {timestamp, status, error, message}} body the project already uses — the same
 * shape {@code GlobalExceptionHandler.handleRateLimit} produces for Resilience4j's
 * {@code RequestNotPermitted}, so a client sees one response shape whichever limiter refused it.
 * A filter cannot reach {@code @RestControllerAdvice} (it runs before the DispatcherServlet),
 * hence the duplication of the shape rather than of the decision.
 */
final class RateLimitHttp {

    static final String RATE_LIMIT_MESSAGE = "Rate limit exceeded";

    private RateLimitHttp() {
    }

    /** The request path with the context path stripped, so patterns are context-independent. */
    static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (uri != null && contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    static void writeTooManyRequests(
            HttpServletResponse response,
            ObjectMapper objectMapper,
            long retryAfterSeconds
    ) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retryAfterSeconds)));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "timestamp", Instant.now().toString(),
                "status", HttpStatus.TOO_MANY_REQUESTS.value(),
                "error", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                "message", RATE_LIMIT_MESSAGE
        ));
    }
}
