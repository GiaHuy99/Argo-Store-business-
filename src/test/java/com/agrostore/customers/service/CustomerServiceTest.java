package com.agrostore.customers.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.agrostore.customers.api.dto.CustomerRequest;
import com.agrostore.customers.api.dto.CustomerResponse;
import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerCropRepository;
import com.agrostore.customers.repository.CustomerRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    CustomerRepository customerRepository;

    @Mock
    CustomerCropRepository customerCropRepository;

    @InjectMocks
    CustomerServiceImpl customerService;

    @Test
    @DisplayName("create returns CustomerResponse with saved entity data")
    void create_returnsCustomerResponse() {
        // Arrange
        CustomerRequest request = new CustomerRequest(
                "Nguyen Van A", "0901234567", null,
                BigDecimal.ZERO, BigDecimal.ZERO, 30, null, null);
        Customer savedEntity = mock(Customer.class);
        when(savedEntity.getId()).thenReturn(1L);
        when(savedEntity.getFullName()).thenReturn("Nguyen Van A");
        when(savedEntity.getPhone()).thenReturn("0901234567");
        when(savedEntity.getCreditLimit()).thenReturn(BigDecimal.ZERO);
        when(savedEntity.getDebtInterestRate()).thenReturn(BigDecimal.ZERO);
        when(customerRepository.save(any(Customer.class))).thenReturn(savedEntity);
        when(customerCropRepository.findByCustomerId(1L)).thenReturn(List.of());

        // Act
        CustomerResponse response = customerService.create(request);

        // Assert
        assertThat(response).isNotNull();
        assertThat(response.fullName()).isEqualTo("Nguyen Van A");
        verify(customerRepository).save(any(Customer.class));
    }

    @Test
    @DisplayName("findById throws CustomerNotFoundException when customer does not exist")
    void findById_throwsCustomerNotFoundException_whenNotFound() {
        // Arrange
        when(customerRepository.findById(99L)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> customerService.findById(99L))
                .isInstanceOf(CustomerNotFoundException.class);
    }

    @Test
    @DisplayName("search calls findAll when search term is blank")
    void search_callsFindAll_whenSearchIsBlank() {
        // Arrange
        Pageable pageable = PageRequest.of(0, 20);
        when(customerRepository.findAll(pageable)).thenReturn(Page.empty());

        // Act
        customerService.search("", pageable);

        // Assert
        verify(customerRepository).findAll(pageable);
        verify(customerRepository, never()).searchByNameOrPhone(any(), any());
    }

    @Test
    @DisplayName("search calls searchByNameOrPhone when search term is present")
    void search_callsSearchByNameOrPhone_whenSearchHasTerm() {
        // Arrange
        Pageable pageable = PageRequest.of(0, 20);
        when(customerRepository.searchByNameOrPhone("coffee", pageable)).thenReturn(Page.empty());

        // Act
        customerService.search("coffee", pageable);

        // Assert
        verify(customerRepository).searchByNameOrPhone("coffee", pageable);
        verify(customerRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    @DisplayName("delete throws CustomerNotFoundException and skips deleteById when customer does not exist")
    void delete_throwsCustomerNotFoundException_whenNotFound() {
        // Arrange
        when(customerRepository.findById(99L)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> customerService.delete(99L))
                .isInstanceOf(CustomerNotFoundException.class);
        verify(customerRepository, never()).deleteById(any());
    }
}
