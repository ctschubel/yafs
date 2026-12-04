package com.yafs.classification.repository;

import com.yafs.classification.domain.PreparedRuleSet;

public interface RuleSetStore {
    PreparedRuleSet current();

    /**
     * Activates a validated snapshot when the expected content version is still current.
     * Returns false when the version no longer matches.
     */
    boolean replace(String expectedVersion, PreparedRuleSet replacement);
}
