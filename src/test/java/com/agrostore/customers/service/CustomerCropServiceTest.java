package com.agrostore.customers.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.agrostore.customers.api.dto.CustomerCropRequest;
import com.agrostore.customers.api.dto.CustomerCropResponse;
import com.agrostore.customers.persistence.AreaUnit;
import com.agrostore.customers.persistence.CropType;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.persistence.CustomerCrop;
import com.agrostore.customers.repository.CustomerCropRepository;
import com.agrostore.customers.repository.CustomerRepository;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class CustomerCropServiceTest {

    @Mock
    CustomerCropRepository cropRepository;

    @Mock
    CustomerRepository customerRepository;

    @InjectMocks
    CustomerCropServiceImpl customerCropService;

    @Test
    @DisplayName("create attaches the looked-up customer to the saved crop entity")
    void create_attachesCorrectCustomer() {
        // Arrange
        Long customerId = 1L;
        Customer customer = mock(Customer.class);
        when(customer.getId()).thenReturn(customerId);
        when(customerRepository.findById(customerId)).thenReturn(Optional.of(customer));

        CustomerCropRequest request = new CustomerCropRequest(
                CropType.COFFEE, BigDecimal.ONE, AreaUnit.CONG, 3, 9, null);

        CustomerCrop savedCrop = mock(CustomerCrop.class);
        when(savedCrop.getId()).thenReturn(1L);
        when(savedCrop.getCustomer()).thenReturn(customer);
        when(cropRepository.save(any(CustomerCrop.class))).thenReturn(savedCrop);

        // Act
        CustomerCropResponse response = customerCropService.create(customerId, request);

        // Assert
        ArgumentCaptor<CustomerCrop> cropCaptor = ArgumentCaptor.forClass(CustomerCrop.class);
        verify(cropRepository).save(cropCaptor.capture());
        assertThat(cropCaptor.getValue().getCustomer()).isEqualTo(customer);
        assertThat(response).isNotNull();
    }

    @Test
    @DisplayName("update throws 403 FORBIDDEN when crop belongs to a different customer")
    void update_throws403_whenCropBelongsToDifferentCustomer() {
        // Arrange
        Long customerId = 1L;
        Long cropId = 10L;
        Customer differentCustomer = mock(Customer.class);
        when(differentCustomer.getId()).thenReturn(999L);

        CustomerCrop crop = mock(CustomerCrop.class);
        when(crop.getCustomer()).thenReturn(differentCustomer);
        when(cropRepository.findById(cropId)).thenReturn(Optional.of(crop));

        CustomerCropRequest request = new CustomerCropRequest(
                CropType.COFFEE, BigDecimal.ONE, AreaUnit.CONG, 3, 9, null);

        // Act & Assert
        assertThatThrownBy(() -> customerCropService.update(customerId, cropId, request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex ->
                        assertThat(((ResponseStatusException) ex).getStatusCode())
                                .isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("delete throws 403 FORBIDDEN and skips deleteById when crop belongs to a different customer")
    void delete_throws403_whenCropBelongsToDifferentCustomer() {
        // Arrange
        Long customerId = 1L;
        Long cropId = 10L;
        Customer differentCustomer = mock(Customer.class);
        when(differentCustomer.getId()).thenReturn(999L);

        CustomerCrop crop = mock(CustomerCrop.class);
        when(crop.getCustomer()).thenReturn(differentCustomer);
        when(cropRepository.findById(cropId)).thenReturn(Optional.of(crop));

        // Act & Assert
        assertThatThrownBy(() -> customerCropService.delete(customerId, cropId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex ->
                        assertThat(((ResponseStatusException) ex).getStatusCode())
                                .isEqualTo(HttpStatus.FORBIDDEN));
        verify(cropRepository, never()).deleteById(any());
    }
}
