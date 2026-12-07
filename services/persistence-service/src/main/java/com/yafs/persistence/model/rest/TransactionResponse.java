package com.yafs.persistence.model.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.yafs.persistence.model.Transaction;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Exposes a stored transaction with a flat key and an exact decimal string.
 *
 * @param userId the user who imported the transaction
 * @param accountIban the user's own normalized account IBAN
 * @param transactionId the SHA-256 row hash
 * @param bookingDate booking day from the bank export
 * @param amount the exact signed decimal amount in plain notation
 * @param currency currency code, EUR in the MVP
 * @param counterpartyName original counterparty name, or null if absent
 * @param purpose original payment reference, or null if absent
 * @param merchantNormalized normalized counterparty name, possibly empty
 * @param category category ID assigned by Classification
 * @param isRecurring whether the transaction has been classified as recurring
 * @param classificationConfigVersion version of the classification rules, or null if absent
 * @param classificationRuleId winning rule ID, or null if absent
 * @param storedAt UTC processing time for the first successful insertion
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@Schema(name = "Booking", requiredProperties = {
        "userId", "accountIban", "transactionId", "bookingDate", "amount", "currency",
        "counterpartyName", "purpose", "merchantNormalized", "category", "isRecurring",
        "classificationConfigVersion", "classificationRuleId", "storedAt"
})
public record TransactionResponse(
        @Schema(minLength = 1) String userId,
        @Schema(pattern = TransactionResponse.ACCOUNT_IBAN_PATTERN) String accountIban,
        @Schema(pattern = TransactionResponse.TRANSACTION_ID_PATTERN) String transactionId,
        @Schema(pattern = TransactionResponse.BOOKING_DATE_PATTERN) LocalDate bookingDate,
        @Schema(pattern = "^-?[0-9]+(\\.[0-9]+)?$", description = "Exact decimal amount. Negative amounts are debits.",
                example = "-27.00") String amount,
        @Schema(allowableValues = {"EUR"}) String currency,
        @Schema(nullable = true) String counterpartyName,
        @Schema(nullable = true) String purpose,
        @Schema(description = "Normalized counterparty, empty when absent.") String merchantNormalized,
        @Schema(minLength = 1, example = "uncategorized") String category,
        @JsonProperty("isRecurring") boolean isRecurring,
        @Schema(nullable = true) String classificationConfigVersion,
        @Schema(nullable = true) String classificationRuleId,
        @Schema(description = "UTC processing time for the first successful insertion.") Instant storedAt) {

    /** Pattern for the normalized own-account IBAN in the HTTP contract. */
    public static final String ACCOUNT_IBAN_PATTERN = "^(DE[0-9]{20}|(?!DE)[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30})$";

    /** Pattern for the lowercase SHA-256 row hash in the HTTP contract. */
    public static final String TRANSACTION_ID_PATTERN = "^[0-9a-f]{64}$";

    /** Pattern for the four-digit ISO booking date in the HTTP contract. */
    public static final String BOOKING_DATE_PATTERN = "^[0-9]{4}-[0-9]{2}-[0-9]{2}$";

    /**
     * Converts a stored transaction to its HTTP representation while preserving nullable fields.
     *
     * @param transaction a stored transaction
     * @return the transaction response with a plain decimal amount
     */
    public static TransactionResponse from(Transaction transaction) {
        var key = transaction.key();
        return new TransactionResponse(key.userId(), key.accountIban(), key.transactionId(), transaction.bookingDate(),
                transaction.amount().toPlainString(), transaction.currency(), transaction.counterpartyName(),
                transaction.purpose(), transaction.merchantNormalized(), transaction.category(),
                transaction.isRecurring(), transaction.classificationConfigVersion(), transaction.classificationRuleId(),
                transaction.storedAt());
    }
}
