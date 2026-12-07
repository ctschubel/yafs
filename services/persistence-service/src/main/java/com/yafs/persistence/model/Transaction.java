package com.yafs.persistence.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A bank transaction with its original classification inputs, enrichment, and first processing time.
 *
 * @param key user, own account, and CSV row hash
 * @param bookingDate booking day from the bank export
 * @param amount exact signed decimal amount
 * @param currency currency code, EUR in the MVP
 * @param counterpartyName original counterparty name, or null if absent
 * @param purpose original payment reference, or null if absent
 * @param merchantNormalized normalized counterparty name, which can be empty
 * @param category category ID assigned by Classification
 * @param isRecurring recurrence flag from the enriched event
 * @param classificationConfigVersion fingerprint of the applied rules, or null if absent
 * @param classificationRuleId winning rule ID, or null if absent
 * @param storedAt UTC processing time associated with the successful first insertion
 */
public record Transaction(
        TransactionKey key,
        LocalDate bookingDate,
        BigDecimal amount,
        String currency,
        String counterpartyName,
        String purpose,
        String merchantNormalized,
        String category,
        boolean isRecurring,
        String classificationConfigVersion,
        String classificationRuleId,
        Instant storedAt) {

    private static final int MAX_AMOUNT_INTEGER_DIGITS = 131_072;
    private static final int MAX_AMOUNT_FRACTION_DIGITS = 16_383;

    /**
     * Creates a transaction that can be stored exactly and read back for its user and account.
     *
     * @throws IllegalArgumentException if a required value is missing, the date or currency is
     *         outside the transaction contract, or the database cannot represent a text or amount value
     */
    public Transaction {
        if (key == null || bookingDate == null || bookingDate.getYear() < 0
                || bookingDate.getYear() > 9999 || storedAt == null) {
            throw new IllegalArgumentException("Invalid booking key, booking date, or processing time.");
        }
        if (amount == null || (long) amount.precision() - amount.scale() > MAX_AMOUNT_INTEGER_DIGITS
                || amount.scale() > MAX_AMOUNT_FRACTION_DIGITS) {
            throw new IllegalArgumentException("Amount is outside PostgreSQL numeric bounds.");
        }
        if (!"EUR".equals(currency) || merchantNormalized == null || category == null || category.isBlank()) {
            throw new IllegalArgumentException("Invalid currency or classification.");
        }
        requireStorableText(counterpartyName);
        requireStorableText(purpose);
        requireStorableText(merchantNormalized);
        requireStorableText(category);
        requireStorableText(classificationConfigVersion);
        requireStorableText(classificationRuleId);
    }

    /**
     * Accepts absent values and text that PostgreSQL can store unchanged.
     *
     * @param value optional transaction text
     * @throws IllegalArgumentException if the text contains a NUL character
     */
    private static void requireStorableText(String value) {
        if (value != null && value.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Booking text contains a NUL character.");
        }
    }
}
