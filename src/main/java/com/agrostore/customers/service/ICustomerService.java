package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerRequest;
import com.agrostore.customers.api.dto.CustomerResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface ICustomerService {
    CustomerResponse create(CustomerRequest request);
    CustomerResponse findById(Long id);
    Page<CustomerResponse> search(String search, Pageable pageable);
    CustomerResponse update(Long id, CustomerRequest request);
    void delete(Long id);
}
