package com.agrostore.inventory.api.dto;

import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProductRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Size(max = 50)  String category,
        @NotBlank @Size(max = 20)  String productType,
        @NotNull BaseUnit baseUnit,
        @NotNull SaleMode saleMode,
        String description
) {}
