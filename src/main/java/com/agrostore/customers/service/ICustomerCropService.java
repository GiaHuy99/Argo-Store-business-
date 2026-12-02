package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerCropRequest;
import com.agrostore.customers.api.dto.CustomerCropResponse;
import java.util.List;

public interface ICustomerCropService {
    List<CustomerCropResponse> findByCustomerId(Long customerId);
    CustomerCropResponse findById(Long customerId, Long cropId);
    CustomerCropResponse create(Long customerId, CustomerCropRequest request);
    CustomerCropResponse update(Long customerId, Long cropId, CustomerCropRequest request);
    void delete(Long customerId, Long cropId);
}
