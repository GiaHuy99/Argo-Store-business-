package com.agrostore.auth.security;

import com.agrostore.auth.config.AdminSeedProperties;
import com.agrostore.auth.config.JwtProperties;
import com.agrostore.auth.config.RateLimitProperties;
import com.agrostore.auth.config.RefreshTokenProperties;
import com.agrostore.auth.filter.ApiRateLimitFilter;
import com.agrostore.auth.filter.AuthRateLimitFilter;
import com.agrostore.auth.service.CustomUserDetailsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties({JwtProperties.class, RefreshTokenProperties.class, AdminSeedProperties.class,
        RateLimitProperties.class})
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final ApiRateLimitFilter apiRateLimitFilter;
    private final AuthRateLimitFilter authRateLimitFilter;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;
    private final List<String> corsAllowedOrigins;
    private final boolean registrationOpen;

    public SecurityConfig(
            JwtAuthFilter jwtAuthFilter,
            ApiRateLimitFilter apiRateLimitFilter,
            AuthRateLimitFilter authRateLimitFilter,
            RestAuthenticationEntryPoint authenticationEntryPoint,
            RestAccessDeniedHandler accessDeniedHandler,
            @Value("${cors.allowed-origins:http://localhost:3000,http://localhost:5173}")
            String corsAllowedOrigins,
            @Value("${app.registration.open:false}") boolean registrationOpen) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.apiRateLimitFilter = apiRateLimitFilter;
        this.authRateLimitFilter = authRateLimitFilter;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.corsAllowedOrigins = Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        this.registrationOpen = registrationOpen;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> {
                auth.requestMatchers("/api/v1/health").permitAll();
                // CRITICAL-S1: self-registration granted ROLE_USER to anyone on the internet,
                // which turned every isAuthenticated() money endpoint into a publicly reachable
                // one. Closed by default; app.registration.open=true re-opens it deliberately.
                if (registrationOpen) {
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/register").permitAll();
                } else {
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/register").hasRole("ADMIN");
                }
                auth
                .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/refresh-token").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/logout").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/admin-register").hasRole("ADMIN")
                // DEBT-01…13: money the shop is owed. Authenticated staff only, never public.
                .requestMatchers("/api/v1/debt/**").authenticated()
                .requestMatchers("/api/v1/debt-payments/**").authenticated()
                .requestMatchers("/api/v1/customers/*/debt", "/api/v1/customers/*/debt/**",
                        "/api/v1/customers/*/debts").authenticated()
                // NOTIF-01/02: who gets warned about money. Reading is staff-wide; the writes
                // carry ADMIN/MANAGER on the controller itself.
                .requestMatchers("/api/v1/notifications/**").authenticated()
                .anyRequest().authenticated();
            })
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
            // The strict per-IP budget on /api/auth/** stays in front of authentication: a login
            // attempt has no principal yet, and refusing it before the password check is the point.
            .addFilterBefore(authRateLimitFilter, JwtAuthFilter.class)
            // The per-principal budget must run *after* JwtAuthFilter, because that is what puts
            // the principal in the SecurityContext. Charging an IP here is what locked a
            // two-clerk counter out of its own debt screens (security review, known issue 2).
            .addFilterAfter(apiRateLimitFilter, JwtAuthFilter.class)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler)
            )
            .headers(headers -> headers
                .frameOptions(fo -> fo.sameOrigin())
                .xssProtection(xss -> xss.disable())
                .referrerPolicy(rp -> rp.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
            );
        return http.build();
    }

    /** Registered in the security chain above; this stops Boot from registering it a second time. */
    @Bean
    public FilterRegistrationBean<ApiRateLimitFilter> apiRateLimitFilterRegistration(ApiRateLimitFilter filter) {
        FilterRegistrationBean<ApiRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<AuthRateLimitFilter> authRateLimitFilterRegistration(AuthRateLimitFilter filter) {
        FilterRegistrationBean<AuthRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(corsAllowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider(
            CustomUserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }
}
