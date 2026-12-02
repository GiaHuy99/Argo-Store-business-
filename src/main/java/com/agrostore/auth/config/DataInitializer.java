package com.agrostore.auth.config;

import com.agrostore.auth.persistence.AppUser;
import com.agrostore.auth.persistence.Role;
import com.agrostore.auth.repository.RoleRepository;
import com.agrostore.auth.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * Seeds roles, an admin account, and sample users on startup.
 * Seeding runs only when app.admin.username and app.admin.password are set.
 */
@Component
public class DataInitializer implements CommandLineRunner {

    private record SeedUser(String fullName, String username) {}

    private static final List<SeedUser> SAMPLE_USERS = List.of(
            new SeedUser("Nguyen Van An",   "nguyenvanan"),
            new SeedUser("Tran Thi Binh",   "tranthibibinh"),
            new SeedUser("Le Van Cuong",     "levancuong"),
            new SeedUser("Pham Thi Dung",   "phamthidung")
    );
    /**
     * CRITICAL-S2: no staff password is compiled in any more. Sample staff accounts are seeded
     * only when an operator supplies one through {@code SAMPLE_USER_PASSWORD}; with the
     * variable unset (the default, including production) nothing is created.
     */
    private final String samplePassword;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AdminSeedProperties adminSeedProperties;

    public DataInitializer(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            AdminSeedProperties adminSeedProperties,
            @Value("${app.sample-users.password:}") String samplePassword
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminSeedProperties = adminSeedProperties;
        this.samplePassword = samplePassword;
    }

    @Override
    @Transactional
    public void run(String... args) {
        Role userRole  = ensureRole("USER");
        Role adminRole = ensureRole("ADMIN");
        // CRITICAL-S1 (point 3) / LOW-S15: the debt module's role matrix uses MANAGER for
        // reversals, opening balances and scoped interest waivers. The enum had the value but
        // nothing ever created the row, so hasAnyRole('ADMIN','MANAGER') matched nobody and
        // looked like it worked.
        ensureRole("MANAGER");

        if (!adminSeedProperties.isEnabled()) {
            return;
        }

        seedAdmin(adminRole);
        seedSampleUsers(userRole);
    }

    private void seedAdmin(Role adminRole) {
        if (userRepository.existsByUsername(adminSeedProperties.username())) {
            return;
        }
        userRepository.save(new AppUser(
                "System Admin",
                adminSeedProperties.username(),
                passwordEncoder.encode(adminSeedProperties.password()),
                Set.of(adminRole)
        ));
    }

    private void seedSampleUsers(Role userRole) {
        if (samplePassword == null || samplePassword.isBlank()) {
            return;
        }
        String encodedPassword = passwordEncoder.encode(samplePassword);
        for (SeedUser seed : SAMPLE_USERS) {
            if (!userRepository.existsByUsername(seed.username())) {
                userRepository.save(new AppUser(
                        seed.fullName(),
                        seed.username(),
                        encodedPassword,
                        Set.of(userRole)
                ));
            }
        }
    }

    private Role ensureRole(String name) {
        return roleRepository.findByName(name).orElseGet(() -> {
            Role role = new Role(name);
            return roleRepository.save(role);
        });
    }
}
