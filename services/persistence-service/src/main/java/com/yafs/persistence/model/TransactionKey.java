package com.yafs.persistence.model;

import java.util.regex.Pattern;

/**
 * Identifies a transaction by its user, own account, and original CSV row hash.
 *
 * @param userId nonblank identifier of the user who imported the transaction
 * @param accountIban uppercase IBAN of the user's own account without separators
 * @param transactionId lowercase hexadecimal SHA-256 hash of the CSV row
 */
public record TransactionKey(String userId, String accountIban, String transactionId) {
    private static final Pattern IBAN = Pattern.compile("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}");
    private static final Pattern GERMAN_IBAN = Pattern.compile("DE[0-9]{20}");
    private static final Pattern ROW_HASH = Pattern.compile("[0-9a-f]{64}");

    /**
     * Creates a transaction key with all three components populated.
     *
     * @throws IllegalArgumentException if the user ID, IBAN, or hash is missing or malformed
     */
    public TransactionKey {
        requireUserId(userId);
        requireAccountIban(accountIban);
        if (transactionId == null || !ROW_HASH.matcher(transactionId).matches()) {
            throw new IllegalArgumentException("Invalid transactionId.");
        }
    }

    /**
     * Checks that a user identifier can be used to select stored transactions.
     *
     * @param userId the user identifier
     * @throws IllegalArgumentException if the identifier is missing, blank, or contains a NUL
     */
    static void requireUserId(String userId) {
        if (userId == null || userId.isBlank() || userId.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid userId.");
        }
    }

    /**
     * Checks an own-account IBAN against the format used in the imported transaction.
     *
     * @param accountIban the normalized own-account IBAN
     * @throws IllegalArgumentException if the IBAN is missing or has an invalid format
     */
    static void requireAccountIban(String accountIban) {
        if (accountIban == null || !IBAN.matcher(accountIban).matches()
                || (accountIban.startsWith("DE") && !GERMAN_IBAN.matcher(accountIban).matches())) {
            throw new IllegalArgumentException("Invalid accountIban.");
        }
    }
}
