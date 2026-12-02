package com.agrostore.customers.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class CustomerCropNotFoundException extends ResponseStatusException {
    public CustomerCropNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "Crop not found: id=" + id);
    }
}
