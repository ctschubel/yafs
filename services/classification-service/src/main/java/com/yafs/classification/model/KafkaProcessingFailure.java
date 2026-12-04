package com.yafs.classification.model;

public final class KafkaProcessingFailure extends RuntimeException {
    public KafkaProcessingFailure(String operation, RuntimeException cause) {
        super(operation + " failed (" + failureKind(cause) + ").", cause);
    }

    private static String failureKind(Throwable cause) {
        Throwable root = cause;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName();
    }
}
