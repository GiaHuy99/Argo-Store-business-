package com.agrostore.inventory.service;

import com.agrostore.inventory.exception.IdempotencyKeyMissingException;
import com.agrostore.inventory.exception.IdempotencyKeyReusedException;
import com.agrostore.inventory.persistence.IdempotencyRecord;
import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.repository.IdempotencyRecordRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Idempotency for POST /sales, /returns, /stock-receipts (BR-42, D8).
 *
 * Flow inside the caller's transaction: {@link #begin} inserts the record first (resource_id = 0),
 * so a concurrent duplicate blocks on the UNIQUE index until the first transaction finishes, then
 * fails with a constraint violation (the caller replays). {@link #complete} attaches the resource id.
 */
@Service
public class IdempotencyService {

    public static final int MAX_KEY_LENGTH = 64;

    private static final ObjectMapper CANONICAL = JsonMapper.builder()
            .findAndAddModules()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
            .build();

    private final IdempotencyRecordRepository repository;

    public IdempotencyService(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    /** Validates the header value; null/blank or too long → 400. */
    public static String requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IdempotencyKeyMissingException("Header 'Idempotency-Key' is required");
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw new IdempotencyKeyMissingException(
                    "Header 'Idempotency-Key' must be at most " + MAX_KEY_LENGTH + " characters");
        }
        return key.trim();
    }

    public String hash(Object request) {
        try {
            byte[] json = CANONICAL.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot hash request", e);
        }
    }

    /**
     * Must run inside the business transaction. Returns the existing resource id when this is a
     * replay of the same request; throws 422 when the key was used with a different body; otherwise
     * inserts a pending record and returns empty.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Long> begin(String key, IdempotentEndpoint endpoint, String requestHash) {
        Optional<IdempotencyRecord> existing = repository.findByIdempotencyKeyAndEndpoint(key, endpoint);
        if (existing.isPresent()) {
            return Optional.of(replayId(existing.get(), key, requestHash));
        }
        repository.saveAndFlush(new IdempotencyRecord(key, endpoint, requestHash));
        return Optional.empty();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(String key, IdempotentEndpoint endpoint, Long resourceId) {
        IdempotencyRecord record = repository.findByIdempotencyKeyAndEndpoint(key, endpoint)
                .orElseThrow(() -> new IllegalStateException("Idempotency record vanished: " + key));
        record.attachResource(resourceId);
    }

    /** Used after a concurrent duplicate lost the race: read the winner's record in a fresh transaction. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<Long> findCompleted(String key, IdempotentEndpoint endpoint, String requestHash) {
        return repository.findByIdempotencyKeyAndEndpoint(key, endpoint)
                .map(r -> replayId(r, key, requestHash));
    }

    private static Long replayId(IdempotencyRecord record, String key, String requestHash) {
        if (!record.getRequestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException(key);
        }
        return record.getResourceId();
    }
}
