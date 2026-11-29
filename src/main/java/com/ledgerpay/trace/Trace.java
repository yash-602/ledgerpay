package com.ledgerpay.trace;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records what the system does while handling one request: idempotency check,
 * risk decision, locks taken, ledger entries written, state changes, events
 * queued, and whether the database transaction committed or rolled back.
 *
 * Tracing is opt-in per request (header X-Trace: true). When it is off, every
 * call here is a cheap no-op, so the production path is unaffected.
 *
 * Stored in a ThreadLocal because one request is handled by one thread from
 * start to finish in Spring MVC.
 */
public final class Trace {

    public enum Stage { REQUEST, IDEMPOTENCY, VALIDATION, FRAUD, LOCK, FUNDS, LEDGER, STATE, OUTBOX, COMMIT, ROLLBACK }

    public record Step(Stage stage, String title, String detail, Map<String, Object> data, double atMs) {
    }

    private static final ThreadLocal<Trace> CURRENT = new ThreadLocal<>();

    private final long startNanos = System.nanoTime();
    private final List<Step> steps = new ArrayList<>();
    private boolean transactionHookRegistered;

    private Trace() {
    }

    public static void start() {
        CURRENT.set(new Trace());
    }

    public static void stop() {
        CURRENT.remove();
    }

    public static boolean active() {
        return CURRENT.get() != null;
    }

    public static List<Step> steps() {
        Trace t = CURRENT.get();
        return t == null ? List.of() : List.copyOf(t.steps);
    }

    public static void step(Stage stage, String title, String detail) {
        step(stage, title, detail, Map.of());
    }

    public static void step(Stage stage, String title, String detail, Map<String, Object> data) {
        Trace t = CURRENT.get();
        if (t != null) {
            t.add(stage, title, detail, data);
        }
    }

    /** Small builder for step data that, unlike Map.of, keeps insertion order and allows nulls. */
    public static Map<String, Object> data(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return map;
    }

    /**
     * Adds a COMMIT or ROLLBACK step when the surrounding database transaction
     * finishes. Safe to call many times; it registers once per transaction.
     */
    public static void onTransactionEnd() {
        Trace t = CURRENT.get();
        if (t == null || t.transactionHookRegistered || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        t.transactionHookRegistered = true;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                t.transactionHookRegistered = false;
                if (status == STATUS_COMMITTED) {
                    t.add(Stage.COMMIT, "Transaction committed",
                            "Every write above became durable together, and the row locks were released.", Map.of());
                } else {
                    t.add(Stage.ROLLBACK, "Transaction rolled back",
                            "Nothing above was saved: no entries, no balance changes, no queued events.", Map.of());
                }
            }
        });
    }

    private void add(Stage stage, String title, String detail, Map<String, Object> data) {
        double atMs = Math.round((System.nanoTime() - startNanos) / 10_000.0) / 100.0;
        steps.add(new Step(stage, title, detail, data, atMs));
    }
}
