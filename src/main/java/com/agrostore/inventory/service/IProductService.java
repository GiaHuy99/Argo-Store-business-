package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.ProductRequest;
import com.agrostore.inventory.api.dto.ProductResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface IProductService {

    ProductResponse create(ProductRequest request);

    ProductResponse findById(Long id);

    Page<ProductResponse> search(String q, Pageable pageable);

    ProductResponse update(Long id, ProductRequest request);

    void delete(Long id);
}
