package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerCropRequest;
import com.agrostore.customers.api.dto.CustomerCropResponse;
import com.agrostore.customers.exception.CustomerCropNotFoundException;
import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.persistence.CustomerCrop;
import com.agrostore.customers.repository.CustomerCropRepository;
import com.agrostore.customers.repository.CustomerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class CustomerCropServiceImpl implements ICustomerCropService {

    private final CustomerCropRepository cropRepository;
    private final CustomerRepository customerRepository;

    public CustomerCropServiceImpl(CustomerCropRepository cropRepository,
                                   CustomerRepository customerRepository) {
        this.cropRepository = cropRepository;
        this.customerRepository = customerRepository;
    }

    @Transactional(readOnly = true)
    public List<CustomerCropResponse> findByCustomerId(Long customerId) {
        customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        return cropRepository.findByCustomerId(customerId).stream()
                .map(CustomerCropResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerCropResponse findById(Long customerId, Long cropId) {
        CustomerCrop crop = cropRepository.findById(cropId)
                .orElseThrow(() -> new CustomerCropNotFoundException(cropId));
        checkOwnership(crop, customerId);
        return CustomerCropResponse.from(crop);
    }

    @Transactional
    public CustomerCropResponse create(Long customerId, CustomerCropRequest request) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        CustomerCrop crop = new CustomerCrop(
                customer,
                request.cropType(),
                request.areaValue(),
                request.areaUnit(),
                request.plantingMonth(),
                request.expectedHarvestMonth(),
                request.notes());
        CustomerCrop saved = cropRepository.save(crop);
        return CustomerCropResponse.from(saved);
    }

    @Transactional
    public CustomerCropResponse update(Long customerId, Long cropId, CustomerCropRequest request) {
        CustomerCrop crop = cropRepository.findById(cropId)
                .orElseThrow(() -> new CustomerCropNotFoundException(cropId));
        checkOwnership(crop, customerId);
        crop.update(
                request.cropType(),
                request.areaValue(),
                request.areaUnit(),
                request.plantingMonth(),
                request.expectedHarvestMonth(),
                request.notes());
        return CustomerCropResponse.from(crop);
    }

    @Transactional
    public void delete(Long customerId, Long cropId) {
        CustomerCrop crop = cropRepository.findById(cropId)
                .orElseThrow(() -> new CustomerCropNotFoundException(cropId));
        checkOwnership(crop, customerId);
        cropRepository.deleteById(cropId);
    }

    private void checkOwnership(CustomerCrop crop, Long customerId) {
        if (!crop.getCustomer().getId().equals(customerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Crop does not belong to customer: id=" + customerId);
        }
    }
}
