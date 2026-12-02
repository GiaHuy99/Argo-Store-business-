package com.agrostore.auth.exception;

/**
 * The presented refresh token was past its expiry. Callers keep the HTTP 401 contract.
 * The service transaction commits the deletion instead of rolling it back.
 */
public class RefreshTokenExpiredException extends RuntimeException {

    public RefreshTokenExpiredException() {
        super("Refresh token was expired. Please login again.");
    }
}
