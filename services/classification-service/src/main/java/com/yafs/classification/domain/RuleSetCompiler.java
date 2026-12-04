package com.yafs.classification.domain;

import com.yafs.classification.model.ClassificationConfig;
import java.io.IOException;
import java.io.InputStream;

/** Validates rule configurations and prepares immutable snapshots for classification. */
public interface RuleSetCompiler {
    /**
     * Reads a JSON configuration and compiles it into a validated snapshot.
     *
     * @param source the input stream containing the classification configuration
     * @return the compiled snapshot
     * @throws IOException if the configuration cannot be read or decoded
     * @throws com.yafs.classification.model.ConfigValidationException if the configuration violates a
     *         classification invariant
     */
    PreparedRuleSet read(InputStream source) throws IOException;

    /**
     * Validates a configuration and prepares deterministic rule order, aliases, and a content version.
     *
     * @param config the configuration to validate and compile
     * @return the prepared rule snapshot
     * @throws com.yafs.classification.model.ConfigValidationException if validation fails
     */
    PreparedRuleSet compile(ClassificationConfig config);
}
