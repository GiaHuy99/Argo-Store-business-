package com.agrostore.inventory.repository;

import com.agrostore.inventory.persistence.IdempotencyRecord;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByIdempotencyKeyAndEndpoint(String idempotencyKey, IdempotentEndpoint endpoint);
}
