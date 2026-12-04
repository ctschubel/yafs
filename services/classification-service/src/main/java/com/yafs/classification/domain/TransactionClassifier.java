package com.yafs.classification.domain;

import java.util.function.Function;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

public interface TransactionClassifier {
    /** Captures the active rule set for one booking. */
    Function<RawTransaction, EnrichedTransaction> usingCurrentRules();
}
