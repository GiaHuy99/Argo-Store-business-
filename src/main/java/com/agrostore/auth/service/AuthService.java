package com.agrostore.auth.service;

import com.agrostore.auth.api.LoginRequest;
import com.agrostore.auth.api.RegisterRequest;
import com.agrostore.auth.exception.RefreshTokenExpiredException;
import com.agrostore.auth.persistence.AppUser;
import com.agrostore.auth.persistence.RefreshToken;
import com.agrostore.auth.persistence.Role;
import com.agrostore.auth.repository.RoleRepository;
import com.agrostore.auth.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final AuthenticationManager authenticationManager;
    private final RoleRepository roleRepository;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            AuthenticationManager authenticationManager,
            RoleRepository roleRepository) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.authenticationManager = authenticationManager;
        this.roleRepository = roleRepository;
    }

    @Transactional
    public void register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already taken");
        }
        Role defaultRole = roleRepository.findByName("USER")
                .orElseGet(() -> roleRepository.save(new Role("USER")));
        Set<Role> roles = new HashSet<>();
        roles.add(defaultRole);
        AppUser user = new AppUser(
                request.fullName(),
                request.username(),
                passwordEncoder.encode(request.password()),
                roles
        );
        userRepository.save(user);
    }

    @Transactional
    public void adminRegister(RegisterRequest request, Set<String> roleNames) {
        if (userRepository.existsByUsername(request.username())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already taken");
        }
        Set<Role> roles = new HashSet<>();
        for (String roleName : roleNames) {
            Role role = roleRepository.findByName(roleName)
                    .orElseGet(() -> roleRepository.save(new Role(roleName)));
            roles.add(role);
        }
        AppUser user = new AppUser(
                request.fullName(),
                request.username(),
                passwordEncoder.encode(request.password()),
                roles
        );
        userRepository.save(user);
    }

    @Transactional
    public LoginResult login(LoginRequest request) {
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password())
        );
        AppUser user = userRepository.findByUsername(request.username())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        String accessToken = jwtService.generateAccessToken(user);
        String plainToken = refreshTokenService.create(user);
        return new LoginResult(accessToken, plainToken);
    }

    @Transactional(noRollbackFor = RefreshTokenExpiredException.class)
    public LoginResult refresh(String plainRefreshToken) {
        RefreshToken current = refreshTokenService.findPresentedToken(plainRefreshToken)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid refresh token"));
        if (current.getExpiresAt().isBefore(Instant.now())) {
            refreshTokenService.delete(current);
            throw new RefreshTokenExpiredException();
        }
        Long userId = current.getUser().getId();
        refreshTokenService.claimForRotation(current);
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        String newPlainToken = refreshTokenService.create(user);
        String accessToken = jwtService.generateAccessToken(user);
        return new LoginResult(accessToken, newPlainToken);
    }

    @Transactional
    public void logout(String plainRefreshToken) {
        refreshTokenService.revoke(plainRefreshToken);
    }

    public record LoginResult(String accessToken, String plainRefreshToken) {
    }
}
