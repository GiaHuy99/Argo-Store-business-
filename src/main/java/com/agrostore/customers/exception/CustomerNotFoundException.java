package com.agrostore.customers.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class CustomerNotFoundException extends ResponseStatusException {

    public CustomerNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "Customer not found: id=" + id);
    }
}
