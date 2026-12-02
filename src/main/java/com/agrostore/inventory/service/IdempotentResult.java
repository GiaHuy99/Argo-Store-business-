package com.agrostore.inventory.service;

/** Body plus whether it is a replay of an earlier request with the same Idempotency-Key (200 vs 201). */
public record IdempotentResult<T>(T body, boolean replayed) {
}
