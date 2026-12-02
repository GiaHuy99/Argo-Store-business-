package com.agrostore.inventory.api;

import com.agrostore.inventory.persistence.IdempotentEndpoint;
import com.agrostore.inventory.service.IdempotencyService;
import com.agrostore.inventory.service.IdempotentResult;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runs an idempotent POST outside the service transaction so a lost race on the
 * idempotency UNIQUE constraint can be answered with the winner's result (D8 step 4).
 * New resource → 201; replay → 200.
 */
public final class IdempotentPost {

    private IdempotentPost() {
    }

    public static <T> ResponseEntity<T> run(IdempotencyService idempotency, IdempotentEndpoint endpoint,
                                     String key, Object request,
                                     Supplier<IdempotentResult<T>> action,
                                     Function<Long, T> loadById) {
        try {
            IdempotentResult<T> result = action.get();
            return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result.body());
        } catch (DataIntegrityViolationException e) {
            if (!isIdempotencyViolation(e)) {
                throw e;
            }
            Long id = idempotency.findCompleted(key, endpoint, idempotency.hash(request))
                    .filter(resourceId -> resourceId > 0)
                    .orElseThrow(() -> e);
            return ResponseEntity.ok(loadById.apply(id));
        }
    }

    private static boolean isIdempotencyViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String m = t.getMessage();
            if (m != null && m.contains("uq_idem_key_endpoint")) {
                return true;
            }
        }
        return false;
    }
}
