package com.agrostore.auth.persistence;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(
        name = "refresh_tokens",
        indexes = {
                @Index(name = "idx_rt_token_hash", columnList = "token_hash", unique = true)
        }
)
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "token_hash", nullable = false, unique = true, updatable = false, length = 64)
    private String tokenHash;

    /**
     * Null on rows written before peppered fingerprints. Those hashes are unsalted SHA-256.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "fingerprint_algorithm", length = 16)
    private FingerprintAlgorithm fingerprintAlgorithm;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @OneToOne
    @JoinColumn(name = "user_id", referencedColumnName = "id", nullable = false, unique = true)
    private AppUser user;

    protected RefreshToken() {
    }

    public RefreshToken(String tokenHash, FingerprintAlgorithm fingerprintAlgorithm,
                        Instant expiresAt, AppUser user) {
        this.tokenHash = tokenHash;
        this.fingerprintAlgorithm = fingerprintAlgorithm;
        this.expiresAt = expiresAt;
        this.user = user;
    }

    public Long getId() {
        return id;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public FingerprintAlgorithm getFingerprintAlgorithm() {
        return fingerprintAlgorithm;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public AppUser getUser() {
        return user;
    }
}
