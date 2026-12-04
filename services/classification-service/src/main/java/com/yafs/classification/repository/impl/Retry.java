package com.yafs.classification.repository.impl;

import java.util.function.Predicate;
import java.util.function.Supplier;
import org.apache.kafka.common.errors.InterruptException;

/** Runs a short, bounded retry sequence for transient adapter operations. */
final class Retry {
    private static final int MAX_ATTEMPTS = 3;
    private static final long INITIAL_BACKOFF_MS = 250;

    /** Prevents instances of this static retry helper. */
    private Retry() {
    }

    /**
     * Runs an operation up to three times, waiting 250 ms and then 500 ms after eligible failures.
     *
     * @param <T> result type of the operation
     * @param operation operation to run
     * @param retryable predicate that decides whether a failure can be retried
     * @return the result of the successful attempt
     * @throws RuntimeException if the operation fails with a non-retryable error or exhausts its attempts
     * @throws InterruptException if the wait is interrupted
     */
    static <T> T run(Supplier<T> operation, Predicate<RuntimeException> retryable) {
        for (int attempt = 1; ; attempt++) {
            try {
                return operation.get();
            } catch (RuntimeException failure) {
                if (attempt == MAX_ATTEMPTS || !retryable.test(failure)) {
                    throw failure;
                }
                try {
                    Thread.sleep(INITIAL_BACKOFF_MS * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new InterruptException(interrupted);
                }
            }
        }
    }
}
