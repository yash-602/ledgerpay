package com.ledgerpay.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerpay.common.BadRequestException;
import com.ledgerpay.common.BusinessRuleException;
import com.ledgerpay.common.ConflictException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Makes a money-moving endpoint safe to retry.
 *
 * Flow for a request with Idempotency-Key K:
 *   1. If K was already completed, return the stored response (no work is repeated).
 *   2. Otherwise, in ONE database transaction:
 *        a. insert a record claiming K  (UNIQUE constraint on scope + key)
 *        b. run the business action     (e.g. post the transfer to the ledger)
 *        c. store the response on the record
 *      Either all three commit, or none do. A crash can never leave money moved
 *      without the key recorded, or the key recorded without the money moved.
 *   3. If two requests with K race, the database lets only one insert win; the
 *      loser's transaction rolls back and it replays the winner's response.
 */
@Service
public class IdempotencyService {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final IdempotencyRecordRepository records;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public IdempotencyService(IdempotencyRecordRepository records,
                              PlatformTransactionManager transactionManager,
                              ObjectMapper json) {
        this.records = records;
        this.tx = new TransactionTemplate(transactionManager);
        this.json = json;
    }

    public ResponseEntity<JsonNode> execute(String scope, String key, Object request,
                                            Supplier<ResponseEntity<?>> action) {
        validateKey(key);
        String requestHash = hash(request);

        var existing = records.findByScopeAndIdemKey(scope, key);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash);
        }

        try {
            return tx.execute(status -> {
                IdempotencyRecord record = records.saveAndFlush(new IdempotencyRecord(scope, key, requestHash));
                ResponseEntity<?> response = action.get();
                JsonNode body = json.valueToTree(response.getBody());
                record.complete(response.getStatusCode().value(), body.toString());
                return ResponseEntity.status(response.getStatusCode())
                        .header(REPLAYED_HEADER, "false")
                        .body(body);
            });
        } catch (DataIntegrityViolationException e) {
            // Lost the race: another request with the same key committed first.
            return records.findByScopeAndIdemKey(scope, key)
                    .map(record -> replay(record, requestHash))
                    .orElseThrow(() -> new ConflictException(
                            "A request with this Idempotency-Key is already in progress. Retry shortly."));
        }
    }

    private ResponseEntity<JsonNode> replay(IdempotencyRecord record, String requestHash) {
        if (!record.getRequestHash().equals(requestHash)) {
            throw new BusinessRuleException("Idempotency-Key was already used with a different request body");
        }
        try {
            return ResponseEntity.status(record.getResponseStatus())
                    .header(REPLAYED_HEADER, "true")
                    .body(json.readTree(record.getResponseBody()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored idempotent response is corrupt", e);
        }
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw new BadRequestException("Idempotency-Key header must not be blank");
        }
        if (key.length() > 255) {
            throw new BadRequestException("Idempotency-Key must be at most 255 characters");
        }
    }

    private String hash(Object request) {
        try {
            byte[] bytes = json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Could not hash request", e);
        }
    }
}
