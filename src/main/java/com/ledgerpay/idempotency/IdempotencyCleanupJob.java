package com.ledgerpay.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/** Keys only need to live as long as a client might retry. Old ones are deleted hourly. */
@Component
public class IdempotencyCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJob.class);

    private final IdempotencyRecordRepository records;
    private final Duration retention;

    public IdempotencyCleanupJob(IdempotencyRecordRepository records,
                                 @Value("${ledgerpay.idempotency.retention}") Duration retention) {
        this.records = records;
        this.retention = retention;
    }

    @Scheduled(cron = "0 15 * * * *")
    @Transactional
    public void deleteExpired() {
        int deleted = records.deleteOlderThan(Instant.now().minus(retention));
        if (deleted > 0) {
            log.info("Deleted {} expired idempotency records", deleted);
        }
    }
}
