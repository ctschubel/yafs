package com.yafs.classification.domain;

import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationResult;
import java.math.BigDecimal;

public interface PreparedRuleSet {
    ClassificationConfig config();

    String version();

    byte[] canonicalJson();

    ClassificationResult classify(String counterpartyName, String purpose, BigDecimal amount);
}
