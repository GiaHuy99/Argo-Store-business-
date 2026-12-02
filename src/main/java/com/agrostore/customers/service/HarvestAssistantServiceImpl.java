package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerHarvestDto;
import com.agrostore.customers.persistence.CustomerCrop;
import com.agrostore.customers.repository.CustomerCropRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
public class HarvestAssistantServiceImpl implements IHarvestAssistantService {

    private final CustomerCropRepository cropRepository;
    private final Clock clock;

    public HarvestAssistantServiceImpl(CustomerCropRepository cropRepository, Clock clock) {
        this.cropRepository = cropRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CustomerHarvestDto> findHarvestSoon(int monthsAhead) {
        List<Integer> months = IntStream.rangeClosed(0, monthsAhead)
                .mapToObj(i -> ((LocalDate.now(clock).getMonthValue() - 1 + i) % 12) + 1)
                .distinct()
                .toList();

        List<CustomerCrop> crops = cropRepository.findByExpectedHarvestMonthIn(months);

        Map<Long, List<CustomerCrop>> byCustomer = crops.stream()
                .collect(Collectors.groupingBy(crop -> crop.getCustomer().getId()));

        return byCustomer.entrySet().stream()
                .map(entry -> {
                    CustomerCrop first = entry.getValue().get(0);
                    List<CustomerHarvestDto.CropSummary> cropSummaries = entry.getValue().stream()
                            .map(crop -> new CustomerHarvestDto.CropSummary(
                                    crop.getId(),
                                    crop.getCropType(),
                                    crop.getAreaValue(),
                                    crop.getAreaUnit(),
                                    crop.getExpectedHarvestMonth()))
                            .toList();
                    return new CustomerHarvestDto(
                            first.getCustomer().getId(),
                            first.getCustomer().getFullName(),
                            first.getCustomer().getPhone(),
                            cropSummaries);
                })
                .toList();
    }
}
