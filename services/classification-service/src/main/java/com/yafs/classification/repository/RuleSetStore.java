package com.yafs.classification.repository;

import com.yafs.classification.domain.PreparedRuleSet;

/** Provides the local rule snapshot and supports atomic, version-checked activation of replacements. */
public interface RuleSetStore {
    /**
     * Reads the current local snapshot for immediate use in classification.
     *
     * @return the active prepared rule set
     */
    PreparedRuleSet current();

    /**
     * Activates a validated snapshot only if the expected content version is still current.
     *
     * @param expectedVersion content version on which the replacement was based
     * @param replacement validated snapshot to activate
     * @return {@code true} when the replacement was accepted, or {@code false} when the version no longer
     *         matches
     * @throws com.yafs.classification.model.ConfigValidationException if the replacement removes a
     *         reserved category ID
     */
    boolean replace(String expectedVersion, PreparedRuleSet replacement);
}
