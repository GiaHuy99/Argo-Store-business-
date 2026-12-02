package com.agrostore.inventory.it;

import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.PackagingUnitRequest;
import com.agrostore.inventory.api.dto.PackagingUnitResponse;
import com.agrostore.inventory.api.dto.ProductRequest;
import com.agrostore.inventory.api.dto.ProductResponse;
import com.agrostore.inventory.api.dto.SaleLineItemRequest;
import com.agrostore.inventory.api.dto.StockReceiptRequest;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.Product;
import com.agrostore.inventory.persistence.ProductPackagingUnit;
import com.agrostore.inventory.persistence.SaleMode;
import com.agrostore.inventory.repository.ProductPackagingUnitRepository;
import com.agrostore.inventory.repository.ProductRepository;
import com.agrostore.inventory.service.IPackagingUnitService;
import com.agrostore.inventory.service.IProductService;
import com.agrostore.inventory.service.IReturnService;
import com.agrostore.inventory.service.ISaleService;
import com.agrostore.inventory.service.IStockReceiptService;
import com.agrostore.testsupport.RequiresDockerCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.List;
import java.util.UUID;

/**
 * Integration tests against a throw-away MySQL 8.4 container (never the developer's database).
 * One container per JVM, shared by all subclasses so the Spring context is cached.
 * Flyway runs V1…V12 and Hibernate validates the schema on startup (backend Step 1 check);
 * the demo seeder also runs (Step 7 check).
 */
@SpringBootTest
@ExtendWith(RequiresDockerCondition.class)
public abstract class InventoryIntegrationTestBase {

    /**
     * Started by Spring Boot's Testcontainers lifecycle support (it manages
     * {@code @ServiceConnection} fields), i.e. only once the Docker condition above has
     * passed —
     * a static {@code start()} here would hit Docker during class initialization and fail
     * the whole suite on a machine without a daemon.
     */
    @ServiceConnection
    protected static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");

    @Autowired protected IProductService productService;
    @Autowired protected IPackagingUnitService unitService;
    @Autowired protected IStockReceiptService receiptService;
    @Autowired protected ISaleService saleService;
    @Autowired protected IReturnService returnService;
    @Autowired protected ProductRepository productRepository;
    @Autowired protected ProductPackagingUnitRepository unitRepository;
    @Autowired protected JdbcTemplate jdbc;

    protected static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    protected static String key() {
        return UUID.randomUUID().toString();
    }

    protected Long product(BaseUnit base, SaleMode mode) {
        ProductResponse p = productService.create(new ProductRequest(
                "IT " + UUID.randomUUID().toString().substring(0, 8), "Test", "TEST", base, mode, null));
        return p.id();
    }

    /** Sealed package unit with whole + partial price; step 0.1 (used only when the product is PARTIAL). */
    protected Long packageUnit(Long productId, String name, String factor, String whole, String partial) {
        PackagingUnitResponse u = unitService.create(productId, new PackagingUnitRequest(
                name, bd(factor), true, bd(whole), partial == null ? null : bd(partial),
                bd("0.1"), bd("0.1"), false));
        return u.id();
    }

    protected Long measureUnit(Long productId, String name, String factor, String partial, String step) {
        PackagingUnitResponse u = unitService.create(productId, new PackagingUnitRequest(
                name, bd(factor), false, null, bd(partial), bd(step), bd(step), false));
        return u.id();
    }

    protected void receive(Long productId, Long unitId, String qty, String pricePerUnit) {
        receiptService.create(new StockReceiptRequest(productId, unitId, bd(qty), bd(pricePerUnit), null));
    }

    protected static CreateSaleRequest sale(SaleLineItemRequest... lines) {
        return new CreateSaleRequest(Arrays.asList(lines));
    }

    protected static SaleLineItemRequest line(Long productId, Long unitId, String qty) {
        return new SaleLineItemRequest(productId, unitId, bd(qty));
    }

    protected BigDecimal stock(Long productId) {
        return productRepository.findById(productId).map(Product::getStockBaseQty).orElseThrow();
    }

    protected int sealed(Long unitId) {
        return unitRepository.findById(unitId).map(ProductPackagingUnit::getSealedCount).orElseThrow();
    }

    protected String display(Long productId) {
        return productService.findById(productId).stockBreakdown().display();
    }

    protected long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    /** Fertilizer 50 kg bag (whole 900 000 / partial 1 000 000) + Kg (20 000), PARTIAL. Returns [product, bao50, kg]. */
    protected List<Long> fertilizer(int bagsReceived) {
        Long p = product(BaseUnit.GRAM, SaleMode.PARTIAL);
        Long bao = packageUnit(p, "Bao 50kg", "50000", "900000", "1000000");
        Long kg = measureUnit(p, "Kg", "1000", "20000", "0.1");
        if (bagsReceived > 0) {
            receive(p, bao, String.valueOf(bagsReceived), "760000");
        }
        return List.of(p, bao, kg);
    }

    /** Starts all tasks at the same moment; returns each result or the exception it threw. */

    @SafeVarargs
    protected static List<Object> runConcurrently(Callable<Object>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> t : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return t.call();
                    } catch (Exception e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> fu : futures) {
                results.add(fu.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
