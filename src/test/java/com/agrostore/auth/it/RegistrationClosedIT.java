package com.agrostore.auth.it;

import com.agrostore.auth.repository.RoleRepository;
import com.agrostore.inventory.it.InventoryIntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CRITICAL-S1 (security review), first half: {@code POST /api/auth/register} was
 * {@code permitAll} and {@code AuthService.register} granted {@code ROLE_USER}
 * unconditionally, so three HTTP calls from anywhere on the internet produced a principal that
 * every {@code isAuthenticated()} money endpoint accepted. Registration is now closed unless
 * {@code app.registration.open=true} is set deliberately.
 *
 * <p>Also covers CRITICAL-S1 point 3 / LOW-S15: the {@code MANAGER} role the debt module's
 * matrix depends on is actually created, so {@code hasAnyRole('ADMIN','MANAGER')} matches
 * somebody instead of merely looking as if it works.
 */
@AutoConfigureMockMvc
class RegistrationClosedIT extends InventoryIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired RoleRepository roleRepository;

    private static final String BODY =
            "{\"fullName\":\"x\",\"username\":\"stranger-x\",\"password\":\"xxxxxxxx\"}";

    @Test
    @DisplayName("an anonymous visitor cannot create an account")
    void anonymousRegistrationIsRefused() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("an ordinary staff account cannot create accounts either — only the owner can")
    void onlyTheOwnerMayRegister() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .with(user("owner").roles("ADMIN")))
                .andExpect(status().is2xxSuccessful());
    }

    @Test
    @DisplayName("USER, ADMIN and MANAGER all exist, so the debt role matrix can match somebody")
    void everyRoleTheMatrixUsesIsProvisioned() {
        assertThat(roleRepository.findByName("USER")).isPresent();
        assertThat(roleRepository.findByName("ADMIN")).isPresent();
        assertThat(roleRepository.findByName("MANAGER")).isPresent();
    }

    @Test
    @DisplayName("no account exists with a password this repository ever published")
    void noSeededAccountHasAPublishedPassword() {
        // The admin and the four sample staff accounts are now seeded only when an operator
        // supplies a password through the environment; the test run supplies none, so none of
        // the accounts whose credentials were published in application.properties exists.
        Long published = jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE username IN "
                        + "('admin','nguyenvanan','tranthibibinh','levancuong','phamthidung')",
                Long.class);
        assertThat(published).isZero();
    }
}
