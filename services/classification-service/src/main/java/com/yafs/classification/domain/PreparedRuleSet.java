package com.yafs.classification.domain;

import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationResult;
import java.math.BigDecimal;

/** An immutable, validated classification snapshot with compiled rules and a content version. */
public interface PreparedRuleSet {
    /**
     * Returns the configuration represented by this snapshot.
     *
     * @return the configuration in canonical resource order
     */
    ClassificationConfig config();

    /**
     * Returns the content version used for optimistic updates and event provenance.
     *
     * @return the lowercase hexadecimal SHA-256 digest of the canonical JSON
     */
    String version();

    /**
     * Returns the canonical JSON representation suitable for export and reloading.
     *
     * @return a copy of the canonical JSON bytes
     */
    byte[] canonicalJson();

    /**
     * Matches the booking against the rules in descending priority and uses the fallback category if none
     * match.
     *
     * @param counterpartyName the original counterparty name, or {@code null} if absent
     * @param purpose the original payment purpose, or {@code null} if absent
     * @param amount the booking amount whose sign determines its direction
     * @return the category, normalized counterparty, and matched rule ID if present
     */
    ClassificationResult classify(String counterpartyName, String purpose, BigDecimal amount);
}
