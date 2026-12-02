package com.agrostore.auth.service;

import com.agrostore.auth.config.JwtProperties;
import com.agrostore.auth.persistence.AppUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.security.Keys;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.List;

@Service
public class JwtService {

    private final JwtProperties jwtProperties;
    private final SecretKey signingKey;

    public JwtService(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        this.signingKey = createSigningKey(jwtProperties.secret());
    }

    private static SecretKey createSigningKey(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "APP_JWT_SECRET is not set, so there is no JWT signing secret. "
                            + "Generate one with: openssl rand -base64 32 — see .env.example.");
        }

        try {
            byte[] decodedSecret = secret.matches(".*[-_].*")
                    ? Decoders.BASE64URL.decode(secret)
                    : Decoders.BASE64.decode(secret);
            if (decodedSecret.length < 32) {
                throw new IllegalStateException(
                        "APP_JWT_SECRET must decode to at least 32 bytes (256 bits). "
                                + "Generate one with: openssl rand -base64 32.");
            }
            return Keys.hmacShaKeyFor(decodedSecret);
        } catch (DecodingException | IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "APP_JWT_SECRET must be valid standard or URL-safe Base64. "
                            + "Generate one with: openssl rand -base64 32.", ex);
        }
    }

    public String generateAccessToken(AppUser user) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(user.getUsername())
                .claim("roles", user.getRoleNames())
                .issuedAt(new Date(now))
                .expiration(new Date(now + jwtProperties.expirationMs()))
                .signWith(signingKey)
                .compact();
    }

    public Authentication toAuthentication(String token) {
        Claims claims = parseClaims(token);
        String username = claims.getSubject();
        @SuppressWarnings("unchecked")
        List<String> roles = claims.get("roles", List.class);
        List<SimpleGrantedAuthority> authorities = roles == null
                ? List.of()
                : roles.stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
        return new UsernamePasswordAuthenticationToken(username, null, authorities);
    }

    public boolean isTokenValid(String token) {
        try {
            Claims claims = parseClaims(token);
            return claims.getExpiration().after(new Date());
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
