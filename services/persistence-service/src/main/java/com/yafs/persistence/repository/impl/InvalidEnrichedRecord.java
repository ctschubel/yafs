package com.yafs.persistence.repository.impl;

/** Identifies an input that cannot become a booking by retrying it. */
final class InvalidEnrichedRecord extends RuntimeException {
    /** Stable reasons published in persistence dead letters. */
    enum Reason {
        INVALID_AVRO("The payload is missing or is not a readable EnrichedTransaction."),
        MISSING_BOOKING_CONTEXT("The booking lacks a user ID or own account IBAN."),
        INVALID_TRANSACTION("The booking fields or Kafka key violate the EnrichedTransaction contract.");

        private final String description;

        /**
         * Associates a reason with its public, data-free description.
         *
         * @param description safe message for the dead-letter payload
         */
        Reason(String description) {
            this.description = description;
        }

        /** @return the description for the dead-letter payload */
        String description() {
            return description;
        }
    }

    private final Reason reason;

    /**
     * Creates a rejection without copying input values into the exception.
     *
     * @param reason contract reason for rejecting the record
     */
    InvalidEnrichedRecord(Reason reason) {
        super(reason.description());
        this.reason = reason;
    }

    /** @return the stable reason for rejecting the input */
    Reason reason() {
        return reason;
    }
}
