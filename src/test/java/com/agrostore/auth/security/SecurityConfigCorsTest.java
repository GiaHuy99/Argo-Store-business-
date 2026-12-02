package com.agrostore.auth.security;

import com.agrostore.auth.filter.AuthRateLimitFilter;
import com.agrostore.auth.filter.ApiRateLimitFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class SecurityConfigCorsTest {

    @Test
    void allowsBothLocalFrontendOrigins() {
        SecurityConfig securityConfig = new SecurityConfig(
                mock(JwtAuthFilter.class),
                mock(ApiRateLimitFilter.class),
                mock(AuthRateLimitFilter.class),
                mock(RestAuthenticationEntryPoint.class),
                mock(RestAccessDeniedHandler.class),
                "http://localhost:3000,http://localhost:5173",
                false);
        var source = securityConfig.corsConfigurationSource();

        assertOriginAllowed(source.getCorsConfiguration(request("http://localhost:5173")),
                "http://localhost:5173");
        assertOriginAllowed(source.getCorsConfiguration(request("http://localhost:3000")),
                "http://localhost:3000");
    }

    private static MockHttpServletRequest request(String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.addHeader("Origin", origin);
        return request;
    }

    private static void assertOriginAllowed(CorsConfiguration configuration, String origin) {
        assertTrue(configuration != null && configuration.checkOrigin(origin) != null);
    }
}
