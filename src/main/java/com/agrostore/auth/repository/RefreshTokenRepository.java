package com.agrostore.auth.repository;

import com.agrostore.auth.persistence.AppUser;
import com.agrostore.auth.persistence.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByUser(AppUser user);

    /**
     * Atomically removes one presented token. A result of 0 means another transaction
     * already consumed it.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("delete from RefreshToken token where token.id = :id and token.tokenHash = :tokenHash")
    int deleteByIdAndTokenHash(@Param("id") Long id, @Param("tokenHash") String tokenHash);

    @Transactional
    void deleteByTokenHash(String tokenHash);
}
