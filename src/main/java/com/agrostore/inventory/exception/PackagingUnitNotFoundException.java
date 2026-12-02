package com.agrostore.inventory.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class PackagingUnitNotFoundException extends ResponseStatusException {

    public PackagingUnitNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "Packaging unit not found: id=" + id);
    }
}
