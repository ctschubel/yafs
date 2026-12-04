package com.yafs.classification.domain.impl;

import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.TransactionClassifier;
import com.yafs.classification.model.InvalidRawRecord;
import com.yafs.classification.repository.RuleSetStore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

/** Validates raw transactions and adds category, counterparty, and rule provenance. */
public final class TransactionClassifierImpl implements TransactionClassifier {
    private static final Pattern TRANSACTION_ID = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern IBAN = Pattern.compile("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}");
    private static final Pattern GERMAN_IBAN = Pattern.compile("DE[0-9]{20}");
    private static final Pattern BOOKING_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern AMOUNT = Pattern.compile("[+-]?[0-9]+(?:\\.[0-9]+)?");

    private final RuleSetStore rules;

    /**
     * Creates a classifier backed by a rule snapshot store.
     *
     * @param rules the store that supplies the current snapshot
     */
    public TransactionClassifierImpl(RuleSetStore rules) {
        this.rules = rules;
    }

    /** {@inheritDoc} */
    @Override
    public Function<RawTransaction, EnrichedTransaction> usingCurrentRules() {
        var snapshot = rules.current();
        return raw -> classify(raw, snapshot);
    }

    /**
     * Enriches one valid booking with data from the supplied snapshot while preserving the original
     * booking fields.
     */
    private static EnrichedTransaction classify(RawTransaction raw, PreparedRuleSet snapshot) {
        BigDecimal amount = validate(raw);
        var result = snapshot.classify(raw.getCounterpartyName(), raw.getPurpose(), amount);
        return EnrichedTransaction.newBuilder()
                .setTransactionId(raw.getTransactionId())
                .setUserId(raw.getUserId())
                .setAccountIban(raw.getAccountIban())
                .setBookingDate(raw.getBookingDate())
                .setAmount(raw.getAmount())
                .setCurrency(raw.getCurrency())
                .setCounterpartyName(raw.getCounterpartyName())
                .setPurpose(raw.getPurpose())
                .setMerchantNormalized(Objects.requireNonNullElse(result.merchantNormalized(), ""))
                .setCategory(result.categoryId())
                .setIsRecurring(false)
                .setClassificationConfigVersion(snapshot.version())
                .setClassificationRuleId(result.ruleId())
                .build();
    }

    /** Validates the required booking context and fields, then parses the amount for matching. */
    private static BigDecimal validate(RawTransaction raw) {
        String iban = raw.getAccountIban();
        if (raw.getUserId() == null || raw.getUserId().isBlank()
                || iban == null || iban.isBlank()) {
            throw new InvalidRawRecord.Error(InvalidRawRecord.MISSING_BOOKING_CONTEXT);
        }
        String id = raw.getTransactionId();
        String date = raw.getBookingDate();
        String amount = raw.getAmount();
        if (!TRANSACTION_ID.matcher(id).matches() || !"EUR".equals(raw.getCurrency())
                || !IBAN.matcher(iban).matches()
                || (iban.startsWith("DE") && !GERMAN_IBAN.matcher(iban).matches())
                || !BOOKING_DATE.matcher(date).matches()
                || !AMOUNT.matcher(amount).matches()) {
            throw new InvalidRawRecord.Error(InvalidRawRecord.INVALID_TRANSACTION);
        }
        try {
            LocalDate.parse(date);
            return new BigDecimal(amount);
        } catch (DateTimeParseException | NumberFormatException invalid) {
            throw new InvalidRawRecord.Error(InvalidRawRecord.INVALID_TRANSACTION);
        }
    }
}
