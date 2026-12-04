package com.yafs.classification.model;

public enum InvalidRawRecord {
    INVALID_AVRO("The payload cannot be read as a RawTransaction."),
    MISSING_BOOKING_CONTEXT("The booking is missing the user ID or own account IBAN."),
    INVALID_TRANSACTION("The booking key, ID, account IBAN, date, amount or currency is invalid.");

    private final String description;

    InvalidRawRecord(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    public static final class Error extends RuntimeException {
        private final InvalidRawRecord reason;

        public Error(InvalidRawRecord reason) {
            super(reason.description());
            this.reason = reason;
        }

        public InvalidRawRecord reason() {
            return reason;
        }
    }
}
