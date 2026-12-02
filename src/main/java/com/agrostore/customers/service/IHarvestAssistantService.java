package com.agrostore.customers.service;

import com.agrostore.customers.api.dto.CustomerHarvestDto;
import java.util.List;

public interface IHarvestAssistantService {
    List<CustomerHarvestDto> findHarvestSoon(int monthsAhead);
}
