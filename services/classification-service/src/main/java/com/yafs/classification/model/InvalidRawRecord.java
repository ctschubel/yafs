package com.yafs.classification.model;

/** Stable reason codes for permanently invalid raw records sent to the dead-letter topic. */
public enum InvalidRawRecord {
    /** The payload cannot be decoded as a raw transaction. */
    INVALID_AVRO("The payload cannot be read as a RawTransaction."),
    /** The user ID or own account identifier is missing. */
    MISSING_BOOKING_CONTEXT("The booking is missing the user ID or own account IBAN."),
    /** A decoded booking field or the Kafka key violates the input contract. */
    INVALID_TRANSACTION("The booking key, ID, account IBAN, date, amount or currency is invalid.");

    private final String description;

    /** Associates a reason code with a static, safe description. */
    InvalidRawRecord(String description) {
        this.description = description;
    }

    /**
     * Provides a diagnostic suitable for the dead-letter event.
     *
     * @return the error description without submitted booking values
     */
    public String description() {
        return description;
    }

    /** Signals that a single input record must be routed to the dead-letter topic. */
    public static final class Error extends RuntimeException {
        private final InvalidRawRecord reason;

        /**
         * Creates an invalid-record failure with a known reason.
         *
         * @param reason the reason recorded in the dead-letter event
         */
        public Error(InvalidRawRecord reason) {
            super(reason.description());
            this.reason = reason;
        }

        /**
         * Returns the stable reason for rejecting the record.
         *
         * @return the invalid-record reason code
         */
        public InvalidRawRecord reason() {
            return reason;
        }
    }
}
