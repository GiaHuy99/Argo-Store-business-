package com.agrostore.auth.service;

import com.agrostore.auth.config.JwtProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Issues the refresh token only as an HttpOnly, Secure, SameSite=Strict cookie
 * scoped to {@code /api/auth}. Access tokens must never be placed in this cookie.
 */
@Component
public class RefreshTokenCookieService {

    public static final String COOKIE_NAME = "refresh_token";
    public static final String COOKIE_PATH = "/api/auth";

    private final JwtProperties jwtProperties;

    public RefreshTokenCookieService(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
    }

    public ResponseCookie issue(String refreshToken) {
        return build(refreshToken, Duration.ofMillis(jwtProperties.refreshExpirationMs()));
    }

    public ResponseCookie clear() {
        return build("", Duration.ZERO);
    }

    private ResponseCookie build(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(jwtProperties.cookieSecure())
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .sameSite("Strict")
                .build();
    }
}
