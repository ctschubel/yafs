package com.yafs.classification.model;

/** Signals that a configuration is malformed or contains conflicting entries. */
public final class ConfigValidationException extends IllegalArgumentException {
    private final boolean conflict;

    /**
     * Creates a failure for the configuration compiler or administration API.
     *
     * @param message description of the failed validation
     * @param conflict whether the failure represents a conflict between configuration entries
     */
    public ConfigValidationException(String message, boolean conflict) {
        super(message);
        this.conflict = conflict;
    }

    /**
     * Distinguishes configuration conflicts from malformed input.
     *
     * @return {@code true} when the failure represents a configuration conflict
     */
    public boolean conflict() {
        return conflict;
    }
}
