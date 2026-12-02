package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.PackagingUnitRequest;
import com.agrostore.inventory.api.dto.PackagingUnitResponse;

import java.util.List;

public interface IPackagingUnitService {

    List<PackagingUnitResponse> findByProduct(Long productId);

    PackagingUnitResponse create(Long productId, PackagingUnitRequest request);

    PackagingUnitResponse update(Long productId, Long unitId, PackagingUnitRequest request);

    void delete(Long productId, Long unitId);
}
