package com.ledgerpay.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Remembers the response to a request that carried an Idempotency-Key.
 * (scope, idem_key) is UNIQUE in the database, which is what makes a key
 * impossible to use twice, even when two requests arrive at the same moment.
 */
@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String scope;

    @Column(name = "idem_key", nullable = false)
    private String idemKey;

    /** SHA-256 of the request body, to detect a key being reused for a different request. */
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_body", length = 20000)
    private String responseBody;

    @Column(nullable = false)
    private Instant createdAt;

    protected IdempotencyRecord() {
    }

    IdempotencyRecord(String scope, String idemKey, String requestHash) {
        this.scope = scope;
        this.idemKey = idemKey;
        this.requestHash = requestHash;
        this.createdAt = Instant.now();
    }

    void complete(int status, String body) {
        this.responseStatus = status;
        this.responseBody = body;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }
}
