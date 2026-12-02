package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerCropRequest;
import com.agrostore.customers.api.dto.CustomerCropResponse;
import com.agrostore.customers.exception.CustomerCropNotFoundException;
import com.agrostore.customers.exception.CustomerNotFoundException;
import com.agrostore.customers.persistence.AreaUnit;
import com.agrostore.customers.persistence.CropType;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.persistence.CustomerCrop;
import com.agrostore.customers.repository.CustomerCropRepository;
import com.agrostore.customers.repository.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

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
class CustomerCropServiceImplTest {

    @Mock
    private CustomerCropRepository cropRepository;

    @Mock
    private CustomerRepository customerRepository;

    private CustomerCropServiceImpl cropService;

    @BeforeEach
    void setUp() {
        cropService = new CustomerCropServiceImpl(cropRepository, customerRepository);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Customer buildCustomer(Long id) {
        Customer customer = new Customer(
                "Nguyen Van A", "0901234567", "123 Main St",
                new BigDecimal("5000000.00"), new BigDecimal("1.50"), 30, null, true);
        try {
            var field = Customer.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(customer, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return customer;
    }

    private CustomerCrop buildCrop(Long cropId, Customer customer) {
        CustomerCrop crop = new CustomerCrop(
                customer,
                CropType.RICE,
                new BigDecimal("5.0000"),
                AreaUnit.CONG,
                3,
                9,
                "Some crop notes"
        );
        try {
            var field = CustomerCrop.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(crop, cropId);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return crop;
    }

    private CustomerCropRequest buildCropRequest() {
        return new CustomerCropRequest(
                CropType.RICE,
                new BigDecimal("5.0000"),
                AreaUnit.CONG,
                3,
                9,
                "Some crop notes"
        );
    }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("create: valid request → saves crop and returns populated response")
    void create_validRequest_returnsResponse() {
        // Arrange
        Long customerId = 1L;
        Customer customer = buildCustomer(customerId);
        CustomerCropRequest request = buildCropRequest();
        CustomerCrop saved = buildCrop(10L, customer);

        when(customerRepository.findById(customerId)).thenReturn(Optional.of(customer));
        when(cropRepository.save(any(CustomerCrop.class))).thenReturn(saved);

        // Act
        CustomerCropResponse response = cropService.create(customerId, request);

        // Assert
        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.customerId()).isEqualTo(customerId);
        assertThat(response.cropType()).isEqualTo(CropType.RICE);
        assertThat(response.areaValue()).isEqualByComparingTo("5.0000");
        assertThat(response.areaUnit()).isEqualTo(AreaUnit.CONG);
        assertThat(response.plantingMonth()).isEqualTo(3);
        assertThat(response.expectedHarvestMonth()).isEqualTo(9);
        assertThat(response.notes()).isEqualTo("Some crop notes");
        verify(cropRepository).save(any(CustomerCrop.class));
    }

    @Test
    @DisplayName("findById: existing crop with correct owner → returns response")
    void findById_existingCropCorrectOwner_returnsResponse() {
        // Arrange
        Customer customer = buildCustomer(1L);
        CustomerCrop crop = buildCrop(10L, customer);
        when(cropRepository.findById(10L)).thenReturn(Optional.of(crop));

        // Act
        CustomerCropResponse response = cropService.findById(1L, 10L);

        // Assert
        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.customerId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("findById: missing crop → throws CustomerCropNotFoundException")
    void findById_missingCrop_throwsCustomerCropNotFoundException() {
        // Arrange
        when(cropRepository.findById(99L)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> cropService.findById(1L, 99L))
                .isInstanceOf(CustomerCropNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    @DisplayName("findById: crop belongs to different customer → throws 403 Forbidden")
    void findById_wrongOwner_throwsForbidden() {
        // Arrange
        Customer owner = buildCustomer(1L);
        CustomerCrop crop = buildCrop(10L, owner);
        when(cropRepository.findById(10L)).thenReturn(Optional.of(crop));

        // Act + Assert — customerId 2L is not the owner
        assertThatThrownBy(() -> cropService.findById(2L, 10L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("findByCustomerId: customer exists → returns list of crop responses")
    void findByCustomerId_customerExists_returnsList() {
        // Arrange
        Customer customer = buildCustomer(1L);
        CustomerCrop crop1 = buildCrop(10L, customer);
        CustomerCrop crop2 = buildCrop(11L, customer);
        when(customerRepository.findById(1L)).thenReturn(Optional.of(customer));
        when(cropRepository.findByCustomerId(1L)).thenReturn(List.of(crop1, crop2));

        // Act
        List<CustomerCropResponse> result = cropService.findByCustomerId(1L);

        // Assert
        assertThat(result).hasSize(2);
        assertThat(result).extracting(CustomerCropResponse::customerId).containsOnly(1L);
    }

    @Test
    @DisplayName("findByCustomerId: missing customer → throws CustomerNotFoundException")
    void findByCustomerId_missingCustomer_throwsCustomerNotFoundException() {
        // Arrange
        when(customerRepository.findById(99L)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> cropService.findByCustomerId(99L))
                .isInstanceOf(CustomerNotFoundException.class)
                .hasMessageContaining("99");
        verify(cropRepository, never()).findByCustomerId(anyLong());
    }

    @Test
    @DisplayName("update: existing crop with correct owner → updates and returns response")
    void update_existingCropCorrectOwner_updatesAndReturns() {
        // Arrange
        Customer customer = buildCustomer(1L);
        CustomerCrop crop = buildCrop(10L, customer);
        CustomerCropRequest request = new CustomerCropRequest(
                CropType.COFFEE,
                new BigDecimal("3.0000"),
                AreaUnit.HECTARE,
                5,
                11,
                "Updated notes"
        );
        when(cropRepository.findById(10L)).thenReturn(Optional.of(crop));

        // Act
        CustomerCropResponse response = cropService.update(1L, 10L, request);

        // Assert
        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.cropType()).isEqualTo(CropType.COFFEE);
        assertThat(response.areaValue()).isEqualByComparingTo("3.0000");
        assertThat(response.areaUnit()).isEqualTo(AreaUnit.HECTARE);
        assertThat(response.notes()).isEqualTo("Updated notes");
    }

    @Test
    @DisplayName("update: missing crop → throws CustomerCropNotFoundException")
    void update_missingCrop_throwsCustomerCropNotFoundException() {
        // Arrange
        when(cropRepository.findById(99L)).thenReturn(Optional.empty());
        CustomerCropRequest request = buildCropRequest();

        // Act + Assert
        assertThatThrownBy(() -> cropService.update(1L, 99L, request))
                .isInstanceOf(CustomerCropNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    @DisplayName("delete: existing crop with correct owner → deletes by id")
    void delete_existingCropCorrectOwner_deletesById() {
        // Arrange
        Customer customer = buildCustomer(1L);
        CustomerCrop crop = buildCrop(10L, customer);
        when(cropRepository.findById(10L)).thenReturn(Optional.of(crop));

        // Act
        cropService.delete(1L, 10L);

        // Assert
        verify(cropRepository).deleteById(10L);
    }

    @Test
    @DisplayName("delete: missing crop → throws CustomerCropNotFoundException")
    void delete_missingCrop_throwsCustomerCropNotFoundException() {
        // Arrange
        when(cropRepository.findById(99L)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> cropService.delete(1L, 99L))
                .isInstanceOf(CustomerCropNotFoundException.class)
                .hasMessageContaining("99");
        verify(cropRepository, never()).deleteById(anyLong());
    }
}
