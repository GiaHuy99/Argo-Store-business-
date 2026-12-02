package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerRequest;
import com.agrostore.customers.api.dto.CustomerResponse;
import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.persistence.CustomerCrop;
import com.agrostore.customers.repository.CustomerCropRepository;
import com.agrostore.customers.repository.CustomerRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class CustomerServiceImpl implements ICustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerCropRepository customerCropRepository;

    public CustomerServiceImpl(CustomerRepository customerRepository,
                               CustomerCropRepository customerCropRepository) {
        this.customerRepository = customerRepository;
        this.customerCropRepository = customerCropRepository;
    }

    @Transactional
    public CustomerResponse create(CustomerRequest request) {
        Customer customer = new Customer(
                request.fullName(),
                request.phone(),
                request.homeAddress(),
                request.creditLimit(),
                request.debtInterestRate(),
                request.debtInterestGraceDays(),
                request.notes(),
                request.isActive());
        Customer saved = customerRepository.save(customer);
        List<CustomerCrop> crops = customerCropRepository.findByCustomerId(saved.getId());
        Map<Long, BigDecimal> haMap = computeTotalHaMap(crops);
        return CustomerResponse.from(saved, haMap.getOrDefault(saved.getId(), BigDecimal.ZERO));
    }

    @Transactional(readOnly = true)
    public CustomerResponse findById(Long id) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new CustomerNotFoundException(id));
        List<CustomerCrop> crops = customerCropRepository.findByCustomerId(id);
        Map<Long, BigDecimal> haMap = computeTotalHaMap(crops);
        return CustomerResponse.from(customer, haMap.getOrDefault(id, BigDecimal.ZERO));
    }

    @Transactional(readOnly = true)
    public Page<CustomerResponse> search(String search, Pageable pageable) {
        Page<Customer> customers = (search == null || search.isBlank())
                ? customerRepository.findAll(pageable)
                : customerRepository.searchByNameOrPhone(search, pageable);

        List<Long> ids = customers.map(Customer::getId).toList();

        Map<Long, BigDecimal> totalHaById = ids.isEmpty()
                ? Map.of()
                : computeTotalHaMap(customerCropRepository.findByCustomerIdIn(ids));

        return customers.map(c ->
                CustomerResponse.from(c, totalHaById.getOrDefault(c.getId(), BigDecimal.ZERO)));
    }

    @Transactional
    public CustomerResponse update(Long id, CustomerRequest request) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new CustomerNotFoundException(id));
        customer.update(
                request.fullName(),
                request.phone(),
                request.homeAddress(),
                request.creditLimit(),
                request.debtInterestRate(),
                request.debtInterestGraceDays(),
                request.notes(),
                request.isActive());
        List<CustomerCrop> crops = customerCropRepository.findByCustomerId(id);
        Map<Long, BigDecimal> haMap = computeTotalHaMap(crops);
        return CustomerResponse.from(customer, haMap.getOrDefault(id, BigDecimal.ZERO));
    }

    @Transactional
    public void delete(Long id) {
        customerRepository.findById(id)
                .orElseThrow(() -> new CustomerNotFoundException(id));
        customerCropRepository.deleteByCustomerId(id);
        customerRepository.deleteById(id);
    }

    private Map<Long, BigDecimal> computeTotalHaMap(List<CustomerCrop> crops) {
        return crops.stream().collect(Collectors.groupingBy(
                c -> c.getCustomer().getId(),
                Collectors.reducing(
                        BigDecimal.ZERO,
                        c -> c.getAreaValue()
                               .multiply(BigDecimal.valueOf(c.getAreaUnit().areaInHectares())),
                        BigDecimal::add)));
    }
}
