package com.agrostore.system.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.agrostore.auth.filter.ApiRateLimitFilter;
import com.agrostore.auth.filter.AuthRateLimitFilter;
import com.agrostore.auth.security.JwtAuthFilter;
import com.agrostore.customers.api.CustomerController;
import com.agrostore.customers.service.ICustomerService;
import com.agrostore.customers.service.IHarvestAssistantService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Bean-validation failures must carry a per-field {@code errors} map, otherwise no form in the
 * UI can show a message next to the offending field ({@code frontend/src/lib/api/errors.ts}
 * reads {@code body.errors}).
 *
 * <p>Uses the customers endpoint simply because it is an ordinary {@code @Valid @RequestBody}
 * endpoint; the handler under test is global.
 */
@WebMvcTest(
        controllers = CustomerController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {AuthRateLimitFilter.class, ApiRateLimitFilter.class, JwtAuthFilter.class}))
@AutoConfigureMockMvc(addFilters = false)
class ValidationErrorShapeTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ICustomerService customerService;

    @MockitoBean
    private IHarvestAssistantService harvestAssistantService;

    /** fullName is @NotBlank and debtInterestGraceDays is @NotNull — both are rejected here. */
    private static final String INVALID_CUSTOMER = """
            {"fullName":"","phone":"0900000000","debtInterestGraceDays":null}
            """;

    @Test
    @DisplayName("invalid @Valid body returns 400 with a per-field errors map")
    void invalidBody_returnsFieldErrorsMap() throws Exception {
        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(INVALID_CUSTOMER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").exists())
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(jsonPath("$.errors.debtInterestGraceDays").exists());
    }

    @Test
    @DisplayName("validation errors keep the RFC 9457 content type and members")
    void invalidBody_staysProblemJson() throws Exception {
        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(INVALID_CUSTOMER))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                // Additive: the standard members Spring would have sent are unchanged.
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Invalid request content."))
                .andExpect(jsonPath("$.status").value(400));
    }

    /** {@code monthsAhead} is {@code @Min(0) @Max(24)} on the method parameter, not on a body. */
    @Test
    @DisplayName("invalid @Validated request param returns 400 with the field in the errors map")
    void invalidRequestParam_returnsFieldErrorsMap() throws Exception {
        mockMvc.perform(get("/api/v1/customers/harvest-soon").param("monthsAhead", "99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.monthsAhead").exists());
    }
}
