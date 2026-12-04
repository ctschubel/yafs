package com.yafs.classification.repository.impl;

import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.model.ConfigValidationException;
import com.yafs.classification.repository.RuleSetStore;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Stores one active rule snapshot and atomically replaces it when its content version matches. */
public final class InMemoryRuleSetStore implements RuleSetStore {
    private final AtomicReference<PreparedRuleSet> active;

    /**
     * Initializes the local store.
     *
     * @param initial validated snapshot to make active
     */
    public InMemoryRuleSetStore(PreparedRuleSet initial) {
        active = new AtomicReference<>(Objects.requireNonNull(initial));
    }

    /** {@inheritDoc} */
    @Override
    public PreparedRuleSet current() {
        return active.get();
    }

    /** {@inheritDoc} */
    @Override
    public boolean replace(String expectedVersion, PreparedRuleSet replacement) {
        Objects.requireNonNull(replacement);
        PreparedRuleSet current;
        do {
            current = active.get();
            if (!current.version().equals(expectedVersion)) {
                return false;
            }
            if (current.version().equals(replacement.version())) {
                return true;
            }
            var replacementIds = replacement.config().categories().stream().map(Category::id)
                    .collect(Collectors.toSet());
            if (current.config().categories().stream().map(Category::id).anyMatch(id -> !replacementIds.contains(id))) {
                throw new ConfigValidationException("Category IDs remain reserved in the catalog", true);
            }
        } while (!active.compareAndSet(current, replacement));
        return true;
    }
}
