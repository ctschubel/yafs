package com.yafs.classification.repository.impl;

import java.util.function.Predicate;
import java.util.function.Supplier;
import org.apache.kafka.common.errors.InterruptException;

final class Retry {
    private static final int MAX_ATTEMPTS = 3;
    private static final long INITIAL_BACKOFF_MS = 250;

    private Retry() {
    }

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
