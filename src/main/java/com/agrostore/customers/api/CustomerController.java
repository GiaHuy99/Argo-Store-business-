package com.agrostore.customers.api;

import com.agrostore.customers.api.dto.CustomerHarvestDto;
import com.agrostore.customers.api.dto.CustomerRequest;
import com.agrostore.customers.api.dto.CustomerResponse;
import com.agrostore.customers.service.ICustomerService;
import com.agrostore.customers.service.IHarvestAssistantService;
import com.agrostore.system.api.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/customers")
@Validated
public class CustomerController {

    private final ICustomerService customerService;
    private final IHarvestAssistantService harvestAssistantService;

    public CustomerController(ICustomerService customerService,
                               IHarvestAssistantService harvestAssistantService) {
        this.customerService = customerService;
        this.harvestAssistantService = harvestAssistantService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<CustomerResponse>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "") @Size(max = 200) String search) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return ResponseEntity.ok(PageResponse.from(customerService.search(search, pageable)));
    }

    @PostMapping
    public ResponseEntity<CustomerResponse> create(@Valid @RequestBody CustomerRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(customerService.create(request));
    }

    // IMPORTANT: declared BEFORE /{id} to avoid path-variable capture
    @GetMapping("/harvest-soon")
    public ResponseEntity<List<CustomerHarvestDto>> harvestSoon(
            @RequestParam(defaultValue = "2") @Min(0) @Max(24) int monthsAhead) {
        return ResponseEntity.ok(harvestAssistantService.findHarvestSoon(monthsAhead));
    }

    @GetMapping("/{id}")
    public ResponseEntity<CustomerResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(customerService.findById(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<CustomerResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody CustomerRequest request) {
        return ResponseEntity.ok(customerService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        customerService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
