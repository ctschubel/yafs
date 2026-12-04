package com.yafs.classification.model;

public final class ConfigValidationException extends IllegalArgumentException {
    private final boolean conflict;

    public ConfigValidationException(String message, boolean conflict) {
        super(message);
        this.conflict = conflict;
    }

    public boolean conflict() {
        return conflict;
    }
}
