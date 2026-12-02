package com.agrostore.reports.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * The reports module owns no table, no entity and no bean with state — the only thing to
 * register is its ceiling (D-F1). Mirrors {@code DebtDomainConfig}.
 */
@Configuration
@EnableConfigurationProperties(ReportsProperties.class)
public class ReportsConfig {
}
