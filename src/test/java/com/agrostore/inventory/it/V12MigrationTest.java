package com.agrostore.inventory.it;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Migrates a database holding V11-era data to V12 (contracts §B, D6, BR-25). Uses its own schema. */
class V12MigrationTest extends InventoryIntegrationTestBase {

    @Test
    @DisplayName("AC 23 / 31: old data → sealed counts on the largest package, shrinkage backfilled, prices renamed")
    void migratesV11Data() throws Exception {
        String db = "mig_" + System.nanoTime();
        try (Connection c = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
             Statement st = c.createStatement()) {
            st.execute("CREATE DATABASE " + db);
        }
        String url = MYSQL.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
        DriverManagerDataSource ds = new DriverManagerDataSource(url, "root", MYSQL.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("11").load().migrate();

        JdbcTemplate j = new JdbcTemplate(ds);
        j.update("INSERT INTO products (id, name, category, product_type, base_unit, stock_base_qty, avg_cost_price_base) "
                + "VALUES (1, 'NPK', 'Phan bon', 'FERT', 'GRAM', 130000, 15.2)");
        j.update("INSERT INTO product_packaging_units (id, product_id, unit_name, conversion_factor, wholesale_price, retail_price, is_default) "
                + "VALUES (1, 1, 'Bao 50kg', 50000, 900000, 1000000, TRUE), (2, 1, 'Bao 25kg', 25000, 480000, 500000, FALSE)");
        // Old rule: 3 bags received, 98% entered stock (147 000 g)
        j.update("INSERT INTO stock_receipts (product_id, packaging_unit_id, received_qty, net_base_qty, purchase_price_per_unit, "
                + "previous_avg_cost, new_avg_cost, received_at) VALUES (1, 1, 3, 147000, 760000, 0, 15.2, NOW())");

        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();

        Map<String, Object> bao50 = j.queryForMap("SELECT * FROM product_packaging_units WHERE id = 1");
        Map<String, Object> bao25 = j.queryForMap("SELECT * FROM product_packaging_units WHERE id = 2");
        assertThat(((Number) bao50.get("sealed_count")).intValue()).isEqualTo(2);   // floor(130000 / 50000)
        assertThat(((Number) bao25.get("sealed_count")).intValue()).isZero();
        assertThat((BigDecimal) bao50.get("whole_package_price")).isEqualByComparingTo("900000");
        assertThat((BigDecimal) bao50.get("partial_price")).isEqualByComparingTo("1000000");

        Map<String, Object> r = j.queryForMap("SELECT * FROM stock_receipts");
        assertThat((BigDecimal) r.get("received_base_qty")).isEqualByComparingTo("147000");
        assertThat((BigDecimal) r.get("shrinkage_base_qty")).isEqualByComparingTo("3000");
        assertThat((BigDecimal) r.get("shrinkage_cost")).isEqualByComparingTo("45600.00");
        assertThat(j.queryForObject("SELECT sale_mode FROM products WHERE id = 1", String.class)).isEqualTo("WHOLE_UNIT");
    }
}
