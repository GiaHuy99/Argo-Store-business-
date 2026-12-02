package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerRequest;
import com.agrostore.customers.api.dto.CustomerResponse;
import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerCropRepository;
import com.agrostore.customers.repository.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceImplTest {

    @Mock
    private CustomerRepository customerRepository;

    @Mock
    private CustomerCropRepository customerCropRepository;

    private CustomerServiceImpl customerService;

    @BeforeEach
    void setUp() {
        customerService = new CustomerServiceImpl(customerRepository, customerCropRepository);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private CustomerRequest buildRequest() {
        return new CustomerRequest(
                "Nguyen Van A",
                "0901234567",
                "123 Main St",
                new BigDecimal("5000000.00"),
                new BigDecimal("1.50"),
                30,
                "Test notes",
                true
        );
    }

    /**
     * Creates a Customer stub that returns non-null for all getter calls.
     * We set id reflectively because Customer has no public setId.
     */
    private Customer buildCustomer(Long id) {
        Customer customer = new Customer(
                "Nguyen Van A",
                "0901234567",
                "123 Main St",
                new BigDecimal("5000000.00"),
                new BigDecimal("1.50"),
                30,
                "Test notes",
                true
        );
        // Inject the id via reflection since the entity has no public setter
        try {
            var field = Customer.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(customer, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return customer;
    }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("create: valid request → saves entity and returns populated response")
    void create_validRequest_returnsResponse() {
        // Arrange
        CustomerRequest request = buildRequest();
        Customer saved = buildCustomer(1L);
        when(customerRepository.save(any(Customer.class))).thenReturn(saved);
        when(customerCropRepository.findByCustomerId(1L)).thenReturn(List.of());

        // Act
        CustomerResponse response = customerService.create(request);

        // Assert
        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.fullName()).isEqualTo("Nguyen Van A");
        assertThat(response.phone()).isEqualTo("0901234567");
        assertThat(response.homeAddress()).isEqualTo("123 Main St");
        assertThat(response.creditLimit()).isEqualByComparingTo("5000000.00");
        assertThat(response.debtInterestRate()).isEqualByComparingTo("1.50");
        assertThat(response.debtInterestGraceDays()).isEqualTo(30);
        assertThat(response.notes()).isEqualTo("Test notes");
        assertThat(response.isActive()).isTrue();
        assertThat(response.totalCropAreaHa()).isEqualByComparingTo("0.0000");
        verify(customerRepository).save(any(Customer.class));
    }

    @Test
    @DisplayName("findById: existing id → returns response with correct fields")
    void findById_existingId_returnsResponse() {
        // Arrange
        Customer customer = buildCustomer(2L);
        when(customerRepository.findById(2L)).thenReturn(Optional.of(customer));
        when(customerCropRepository.findByCustomerId(2L)).thenReturn(List.of());

        // Act
        CustomerResponse response = customerService.findById(2L);

        // Assert
        assertThat(response.id()).isEqualTo(2L);
        assertThat(response.fullName()).isEqualTo("Nguyen Van A");
        assertThat(response.totalCropAreaHa()).isEqualByComparingTo("0.0000");
    }

    @Test
    @DisplayName("findById: missing id → throws CustomerNotFoundException")
    void findById_missingId_throwsCustomerNotFoundException() {
        // Arrange
        when(customerRepository.findById(99L)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> customerService.findById(99L))
                .isInstanceOf(CustomerNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    @DisplayName("update: existing id → updates entity and returns updated response")
    void update_existingId_updatesAndReturnsResponse() {
        // Arrange
        Customer customer = buildCustomer(3L);
        CustomerRequest request = new CustomerRequest(
                "Tran Thi B",
                "0912345678",
                "789 New St",
                new BigDecimal("8000000.00"),
                new BigDecimal("2.00"),
                45,
                "Updated notes",
                false
        );
        when(customerRepository.findById(3L)).thenReturn(Optional.of(customer));
        when(customerCropRepository.findByCustomerId(3L)).thenReturn(List.of());

        // Act
        CustomerResponse response = customerService.update(3L, request);

        // Assert
        assertThat(response.id()).isEqualTo(3L);
        assertThat(response.fullName()).isEqualTo("Tran Thi B");
        assertThat(response.phone()).isEqualTo("0912345678");
        assertThat(response.notes()).isEqualTo("Updated notes");
    }

    @Test
    @DisplayName("update: missing id → throws CustomerNotFoundException")
    void update_missingId_throwsCustomerNotFoundException() {
        // Arrange
        when(customerRepository.findById(99L)).thenReturn(Optional.empty());
        CustomerRequest request = buildRequest();

        // Act + Assert
        assertThatThrownBy(() -> customerService.update(99L, request))
                .isInstanceOf(CustomerNotFoundException.class)
                .hasMessageContaining("99");
        verify(customerRepository, never()).save(any());
    }

    @Test
    @DisplayName("delete: existing id → deletes crops first, then deletes customer")
    void delete_existingId_deletesCustomerAndCrops() {
        // Arrange
        Customer customer = buildCustomer(4L);
        when(customerRepository.findById(4L)).thenReturn(Optional.of(customer));

        // Act
        customerService.delete(4L);

        // Assert
        verify(customerCropRepository).deleteByCustomerId(4L);
        verify(customerRepository).deleteById(4L);
    }

    @Test
    @DisplayName("delete: missing id → throws CustomerNotFoundException and does not delete")
    void delete_missingId_throwsCustomerNotFoundException() {
        // Arrange
        when(customerRepository.findById(99L)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> customerService.delete(99L))
                .isInstanceOf(CustomerNotFoundException.class)
                .hasMessageContaining("99");
        verify(customerCropRepository, never()).deleteByCustomerId(anyLong());
        verify(customerRepository, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("search: non-blank search term → delegates to searchByNameOrPhone")
    void search_withSearchTerm_callsSearchByNameOrPhone() {
        // Arrange
        Pageable pageable = PageRequest.of(0, 10);
        Customer customer = buildCustomer(5L);
        Page<Customer> page = new PageImpl<>(List.of(customer));
        when(customerRepository.searchByNameOrPhone("Van A", pageable)).thenReturn(page);
        when(customerCropRepository.findByCustomerIdIn(List.of(5L))).thenReturn(List.of());

        // Act
        Page<CustomerResponse> result = customerService.search("Van A", pageable);

        // Assert
        assertThat(result.getTotalElements()).isEqualTo(1);
        verify(customerRepository).searchByNameOrPhone("Van A", pageable);
        verify(customerRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    @DisplayName("search: blank search term → delegates to findAll")
    void search_blankSearch_callsFindAll() {
        // Arrange
        Pageable pageable = PageRequest.of(0, 10);
        Customer customer = buildCustomer(6L);
        Page<Customer> page = new PageImpl<>(List.of(customer));
        when(customerRepository.findAll(pageable)).thenReturn(page);
        when(customerCropRepository.findByCustomerIdIn(List.of(6L))).thenReturn(List.of());

        // Act
        Page<CustomerResponse> result = customerService.search("   ", pageable);

        // Assert
        assertThat(result.getTotalElements()).isEqualTo(1);
        verify(customerRepository).findAll(pageable);
        verify(customerRepository, never()).searchByNameOrPhone(any(), any());
    }
}
