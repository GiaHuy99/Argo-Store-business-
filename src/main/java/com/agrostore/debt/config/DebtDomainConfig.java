package com.agrostore.debt.config;

import com.agrostore.debt.domain.DebtBalanceAssembler;
import com.agrostore.debt.domain.InterestCalculator;
import com.agrostore.debt.domain.PaymentAllocator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The {@code debt.domain} classes are pure Java — no Spring annotations, no JPA, no clock —
 * so they are registered here instead of being component-scanned (D1). That keeps them
 * unit-testable with a plain constructor call.
 */
@Configuration
@EnableConfigurationProperties(DebtLimitsProperties.class)
public class DebtDomainConfig {

    @Bean
    public InterestCalculator interestCalculator() {
        return new InterestCalculator();
    }

    @Bean
    public PaymentAllocator paymentAllocator() {
        return new PaymentAllocator();
    }

    @Bean
    public DebtBalanceAssembler debtBalanceAssembler() {
        return new DebtBalanceAssembler();
    }
}
