package com.agrostore.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.admin")
public record AdminSeedProperties(String username, String password) {

    public boolean isEnabled() {
        return username != null && !username.isBlank()
                && password != null && !password.isBlank();
    }
}
