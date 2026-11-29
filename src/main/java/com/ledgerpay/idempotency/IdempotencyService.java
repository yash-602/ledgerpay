package com.ledgerpay.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerpay.common.BadRequestException;
import com.ledgerpay.common.BusinessRuleException;
import com.ledgerpay.common.ConflictException;
import com.ledgerpay.trace.Trace;
import com.ledgerpay.trace.Trace.Stage;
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
        Trace.step(Stage.IDEMPOTENCY, "New Idempotency-Key", "No earlier request used key " + shortKey(key) + ", so this one is processed.");

        try {
            return tx.execute(status -> {
                Trace.onTransactionEnd();
                IdempotencyRecord record = records.saveAndFlush(new IdempotencyRecord(scope, key, requestHash));
                Trace.step(Stage.IDEMPOTENCY, "Key claimed",
                        "Inserted the key inside the same database transaction as the work below. UNIQUE(scope, key) makes a "
                                + "simultaneous duplicate fail at this exact point.");
                ResponseEntity<?> response = action.get();
                JsonNode body = json.valueToTree(response.getBody());
                record.complete(response.getStatusCode().value(), body.toString());
                Trace.step(Stage.IDEMPOTENCY, "Response stored with the key",
                        "HTTP " + response.getStatusCode().value() + " saved in the same transaction, so a retry gets exactly this response.");
                return ResponseEntity.status(response.getStatusCode())
                        .header(REPLAYED_HEADER, "false")
                        .body(body);
            });
        } catch (DataIntegrityViolationException e) {
            // Lost the race: another request with the same key committed first.
            Trace.step(Stage.IDEMPOTENCY, "Lost the race to a duplicate request",
                    "Another request with the same key inserted it first, so this transaction was rolled back and does nothing.");
            return records.findByScopeAndIdemKey(scope, key)
                    .map(record -> replay(record, requestHash))
                    .orElseThrow(() -> new ConflictException(
                            "A request with this Idempotency-Key is already in progress. Retry shortly."));
        }
    }

    private ResponseEntity<JsonNode> replay(IdempotencyRecord record, String requestHash) {
        if (!record.getRequestHash().equals(requestHash)) {
            Trace.step(Stage.IDEMPOTENCY, "Key reused with a different body",
                    "The stored request hash does not match. Rejected instead of silently replaying a different operation.");
            throw new BusinessRuleException("Idempotency-Key was already used with a different request body");
        }
        Trace.step(Stage.IDEMPOTENCY, "Key seen before: replaying the stored response",
                "The original request already committed. Nothing runs again: no risk check, no locks, no ledger writes.",
                Trace.data("originalStatus", record.getResponseStatus()));
        try {
            return ResponseEntity.status(record.getResponseStatus())
                    .header(REPLAYED_HEADER, "true")
                    .body(json.readTree(record.getResponseBody()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored idempotent response is corrupt", e);
        }
    }

    private static String shortKey(String key) {
        return key.length() > 8 ? key.substring(0, 8) + "..." : key;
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
