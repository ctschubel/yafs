package com.yafs.classification.domain;

import java.util.function.Function;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

/** Enriches a raw booking with classification data from a selected rule snapshot. */
public interface TransactionClassifier {
    /**
     * Captures the active rule snapshot for one booking. The returned function keeps that snapshot even if
     * a new version is activated before it runs.
     *
     * @return a function that validates and enriches a booking with the captured snapshot
     * @see com.yafs.classification.model.InvalidRawRecord.Error
     */
    Function<RawTransaction, EnrichedTransaction> usingCurrentRules();
}
