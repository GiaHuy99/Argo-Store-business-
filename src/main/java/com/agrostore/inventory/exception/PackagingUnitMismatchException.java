package com.agrostore.inventory.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class PackagingUnitMismatchException extends ResponseStatusException {

    public PackagingUnitMismatchException(Long packagingUnitId, Long productId) {
        super(HttpStatus.BAD_REQUEST,
                "Packaging unit id=" + packagingUnitId
                        + " does not belong to product id=" + productId);
    }
}
