package com.agrostore.customers.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.agrostore.customers.api.dto.CustomerHarvestDto;
import com.agrostore.customers.persistence.AreaUnit;
import com.agrostore.customers.persistence.CropType;
import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.persistence.CustomerCrop;
import com.agrostore.customers.repository.CustomerCropRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HarvestAssistantServiceTest {

    @Mock
    CustomerCropRepository cropRepository;

    private HarvestAssistantServiceImpl service;

    private Clock clockAt(int year, int month, int day) {
        return Clock.fixed(
                LocalDate.of(year, month, day)
                        .atStartOfDay(ZoneId.systemDefault())
                        .toInstant(),
                ZoneId.systemDefault());
    }

    @Test
    @DisplayName("monthsAhead=1 in December produces month list [12, 1]")
    void monthsAhead1_inDecember_returnsMonths12and1() {
        // Arrange
        service = new HarvestAssistantServiceImpl(cropRepository, clockAt(2024, 12, 1));
        when(cropRepository.findByExpectedHarvestMonthIn(anyList())).thenReturn(List.of());

        // Act
        service.findHarvestSoon(1);

        // Assert
        ArgumentCaptor<List<Integer>> monthsCaptor = ArgumentCaptor.forClass(List.class);
        verify(cropRepository).findByExpectedHarvestMonthIn(monthsCaptor.capture());
        assertThat(monthsCaptor.getValue()).containsExactly(12, 1);
    }

    @Test
    @DisplayName("monthsAhead=3 in October produces month list [10, 11, 12, 1]")
    void monthsAhead3_inOctober_returnsMonths10thru1() {
        // Arrange
        service = new HarvestAssistantServiceImpl(cropRepository, clockAt(2024, 10, 1));
        when(cropRepository.findByExpectedHarvestMonthIn(anyList())).thenReturn(List.of());

        // Act
        service.findHarvestSoon(3);

        // Assert
        ArgumentCaptor<List<Integer>> monthsCaptor = ArgumentCaptor.forClass(List.class);
        verify(cropRepository).findByExpectedHarvestMonthIn(monthsCaptor.capture());
        assertThat(monthsCaptor.getValue()).containsExactly(10, 11, 12, 1);
    }

    @Test
    @DisplayName("monthsAhead=0 returns current month only")
    void monthsAhead0_returnsCurrentMonthOnly() {
        // Arrange
        service = new HarvestAssistantServiceImpl(cropRepository, clockAt(2024, 5, 15));
        when(cropRepository.findByExpectedHarvestMonthIn(anyList())).thenReturn(List.of());

        // Act
        service.findHarvestSoon(0);

        // Assert
        ArgumentCaptor<List<Integer>> monthsCaptor = ArgumentCaptor.forClass(List.class);
        verify(cropRepository).findByExpectedHarvestMonthIn(monthsCaptor.capture());
        assertThat(monthsCaptor.getValue()).containsExactly(5);
    }

    @Test
    @DisplayName("two crops belonging to the same customer are grouped into one CustomerHarvestDto")
    void results_groupedByCustomer() {
        // Arrange
        service = new HarvestAssistantServiceImpl(cropRepository, clockAt(2024, 3, 1));

        Customer customer = mock(Customer.class);
        when(customer.getId()).thenReturn(1L);
        when(customer.getFullName()).thenReturn("Nguyen Van A");
        when(customer.getPhone()).thenReturn("0901234567");

        CustomerCrop crop1 = mock(CustomerCrop.class);
        when(crop1.getId()).thenReturn(1L);
        when(crop1.getCustomer()).thenReturn(customer);
        when(crop1.getCropType()).thenReturn(CropType.COFFEE);
        when(crop1.getAreaValue()).thenReturn(BigDecimal.ONE);
        when(crop1.getAreaUnit()).thenReturn(AreaUnit.CONG);
        when(crop1.getExpectedHarvestMonth()).thenReturn(3);

        CustomerCrop crop2 = mock(CustomerCrop.class);
        when(crop2.getId()).thenReturn(2L);
        when(crop2.getCustomer()).thenReturn(customer);
        when(crop2.getCropType()).thenReturn(CropType.RICE);
        when(crop2.getAreaValue()).thenReturn(BigDecimal.TEN);
        when(crop2.getAreaUnit()).thenReturn(AreaUnit.SAO);
        when(crop2.getExpectedHarvestMonth()).thenReturn(3);

        when(cropRepository.findByExpectedHarvestMonthIn(anyList()))
                .thenReturn(List.of(crop1, crop2));

        // Act
        List<CustomerHarvestDto> result = service.findHarvestSoon(0);

        // Assert
        assertThat(result).hasSize(1);
        assertThat(result.get(0).customerId()).isEqualTo(1L);
        assertThat(result.get(0).fullName()).isEqualTo("Nguyen Van A");
        assertThat(result.get(0).crops()).hasSize(2);
    }
}
