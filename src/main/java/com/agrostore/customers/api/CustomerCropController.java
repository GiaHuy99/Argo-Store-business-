package com.agrostore.customers.api;

import com.agrostore.customers.api.dto.CustomerCropRequest;
import com.agrostore.customers.api.dto.CustomerCropResponse;
import com.agrostore.customers.service.ICustomerCropService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/customers/{customerId}/crops")
public class CustomerCropController {

    private final ICustomerCropService customerCropService;

    public CustomerCropController(ICustomerCropService customerCropService) {
        this.customerCropService = customerCropService;
    }

    @GetMapping
    public ResponseEntity<List<CustomerCropResponse>> list(@PathVariable Long customerId) {
        return ResponseEntity.ok(customerCropService.findByCustomerId(customerId));
    }

    @PostMapping
    public ResponseEntity<CustomerCropResponse> create(
            @PathVariable Long customerId,
            @Valid @RequestBody CustomerCropRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(customerCropService.create(customerId, request));
    }

    @GetMapping("/{cropId}")
    public ResponseEntity<CustomerCropResponse> getById(
            @PathVariable Long customerId,
            @PathVariable Long cropId) {
        return ResponseEntity.ok(customerCropService.findById(customerId, cropId));
    }

    @PutMapping("/{cropId}")
    public ResponseEntity<CustomerCropResponse> update(
            @PathVariable Long customerId,
            @PathVariable Long cropId,
            @Valid @RequestBody CustomerCropRequest request) {
        return ResponseEntity.ok(customerCropService.update(customerId, cropId, request));
    }

    @DeleteMapping("/{cropId}")
    public ResponseEntity<Void> delete(
            @PathVariable Long customerId,
            @PathVariable Long cropId) {
        customerCropService.delete(customerId, cropId);
        return ResponseEntity.noContent().build();
    }
}
