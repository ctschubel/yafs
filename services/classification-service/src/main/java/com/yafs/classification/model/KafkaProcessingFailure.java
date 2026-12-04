package com.yafs.classification.model;

/**
 * A transport-facing failure that identifies the operation and cause type without exposing booking data in
 * logs.
 */
public sealed class KafkaProcessingFailure extends RuntimeException permits KafkaProcessingFailure.Retryable {
    /**
     * Creates a sanitized error for the listener container.
     *
     * @param operation safe description of the operation that failed
     * @param cause original failure used to determine the cause type
     */
    public KafkaProcessingFailure(String operation, Throwable cause) {
        // Spring logs listener exceptions. Underlying exception messages may contain booking data.
        super(operation + " failed (" + failureKind(cause) + ").");
    }

    /** Finds the most specific cause type for diagnostics. */
    private static String failureKind(Throwable cause) {
        Throwable root = cause;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName();
    }

    /** Identifies a transient Kafka failure for which the whole batch can be retried. */
    public static final class Retryable extends KafkaProcessingFailure {
        /**
         * Creates a retryable error with sanitized diagnostics.
         *
         * @param operation safe description of the operation that failed
         * @param cause original failure used to determine the cause type
         */
        public Retryable(String operation, Throwable cause) {
            super(operation, cause);
        }
    }
}
