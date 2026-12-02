package com.agrostore.inventory.service;

import com.agrostore.inventory.api.dto.ProductRequest;
import com.agrostore.inventory.api.dto.ProductResponse;
import com.agrostore.inventory.exception.ProductNotFoundException;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.repository.ProductPackagingUnitRepository;
import com.agrostore.inventory.repository.ProductRepository;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceImplTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ProductPackagingUnitRepository packagingUnitRepository;

    private ProductServiceImpl productService;

    @BeforeEach
    void setUp() {
        productService = new ProductServiceImpl(productRepository, packagingUnitRepository);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private ProductRequest buildRequest() {
        return new ProductRequest(
                "Phan bón NPK",
                "Phân bón",
                "FERTILIZER",
                BaseUnit.GRAM,
                SaleMode.WHOLE_UNIT,
                "Phân bón đa dụng NPK"
        );
    }

    private Product buildProduct(Long id) {
        Product product = new Product(
                "Phan bón NPK",
                "Phân bón",
                "FERTILIZER",
                BaseUnit.GRAM,
                "Phân bón đa dụng NPK"
        );
        try {
            var field = Product.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(product, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return product;
    }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("create: valid request → saves entity and returns populated response")
    void create_validRequest_savesAndReturnsResponse() {
        // Arrange
        ProductRequest request = buildRequest();
        Product saved = buildProduct(1L);
        when(productRepository.save(any(Product.class))).thenReturn(saved);
        when(packagingUnitRepository.findByProductIdAndIsActiveTrue(1L)).thenReturn(List.of());

        // Act
        ProductResponse response = productService.create(request);

        // Assert
        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.name()).isEqualTo("Phan bón NPK");
        assertThat(response.category()).isEqualTo("Phân bón");
        assertThat(response.productType()).isEqualTo("FERTILIZER");
        assertThat(response.baseUnit()).isEqualTo(BaseUnit.GRAM.name());
        assertThat(response.isActive()).isTrue();
        verify(productRepository).save(any(Product.class));
    }

    @Test
    @DisplayName("findById: existing id → returns response with packaging units")
    void findById_existingId_returnsResponse() {
        // Arrange
        Product product = buildProduct(2L);
        when(productRepository.findById(2L)).thenReturn(Optional.of(product));
        when(packagingUnitRepository.findByProductIdAndIsActiveTrue(2L)).thenReturn(List.of());

        // Act
        ProductResponse response = productService.findById(2L);

        // Assert
        assertThat(response.id()).isEqualTo(2L);
        assertThat(response.name()).isEqualTo("Phan bón NPK");
        assertThat(response.packagingUnits()).isNotNull();
    }

    @Test
    @DisplayName("findById: missing id → throws ProductNotFoundException")
    void findById_missingId_throwsProductNotFoundException() {
        // Arrange
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> productService.findById(99L))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    @DisplayName("update: existing id → updates product and returns updated response")
    void update_existingId_updatesAndReturnsResponse() {
        // Arrange
        Product product = buildProduct(3L);
        ProductRequest request = new ProductRequest(
                "Thuốc trừ sâu",
                "Thuốc BVTV",
                "PESTICIDE",
                BaseUnit.MILLILITER,
                SaleMode.WHOLE_UNIT,
                "Thuốc trừ sâu sinh học"
        );
        when(productRepository.findById(3L)).thenReturn(Optional.of(product));
        when(packagingUnitRepository.findByProductIdAndIsActiveTrue(3L)).thenReturn(List.of());

        // Act
        ProductResponse response = productService.update(3L, request);

        // Assert
        assertThat(response.id()).isEqualTo(3L);
        assertThat(response.name()).isEqualTo("Thuốc trừ sâu");
        assertThat(response.category()).isEqualTo("Thuốc BVTV");
    }

    @Test
    @DisplayName("update: missing id → throws ProductNotFoundException without saving")
    void update_missingId_throwsProductNotFoundException() {
        // Arrange
        when(productRepository.findById(99L)).thenReturn(Optional.empty());
        ProductRequest request = buildRequest();

        // Act + Assert
        assertThatThrownBy(() -> productService.update(99L, request))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("99");
        verify(productRepository, never()).save(any());
    }

    @Test
    @DisplayName("delete: existing id → deletes product by id")
    void delete_existingId_deletesProduct() {
        // Arrange
        Product product = buildProduct(4L);
        when(productRepository.findById(4L)).thenReturn(Optional.of(product));

        // Act
        productService.delete(4L);

        // Assert
        verify(productRepository).deleteById(4L);
    }

    @Test
    @DisplayName("delete: missing id → throws ProductNotFoundException and does not delete")
    void delete_missingId_throwsProductNotFoundException() {
        // Arrange
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> productService.delete(99L))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("99");
        verify(productRepository, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("search: non-blank term → delegates to searchByNameOrCategory")
    void search_nonBlankTerm_callsSearchQuery() {
        // Arrange
        Pageable pageable = PageRequest.of(0, 20);
        Product product = buildProduct(5L);
        Page<Product> page = new PageImpl<>(List.of(product));
        when(productRepository.searchByNameOrCategory("NPK", pageable)).thenReturn(page);
        when(packagingUnitRepository.findByProductIdIn(List.of(5L))).thenReturn(List.of());

        // Act
        Page<ProductResponse> result = productService.search("NPK", pageable);

        // Assert
        assertThat(result.getTotalElements()).isEqualTo(1);
        verify(productRepository).searchByNameOrCategory("NPK", pageable);
        verify(productRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    @DisplayName("search: blank term → delegates to findAll")
    void search_blankTerm_callsFindAll() {
        // Arrange
        Pageable pageable = PageRequest.of(0, 20);
        Product product = buildProduct(6L);
        Page<Product> page = new PageImpl<>(List.of(product));
        when(productRepository.findAll(pageable)).thenReturn(page);
        when(packagingUnitRepository.findByProductIdIn(List.of(6L))).thenReturn(List.of());

        // Act
        Page<ProductResponse> result = productService.search("   ", pageable);

        // Assert
        assertThat(result.getTotalElements()).isEqualTo(1);
        verify(productRepository).findAll(pageable);
        verify(productRepository, never()).searchByNameOrCategory(anyString(), any(Pageable.class));
    }
}
