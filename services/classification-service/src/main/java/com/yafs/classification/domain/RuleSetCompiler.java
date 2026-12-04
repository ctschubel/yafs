package com.yafs.classification.domain;

import com.yafs.classification.model.ClassificationConfig;
import java.io.IOException;
import java.io.InputStream;

public interface RuleSetCompiler {
    PreparedRuleSet read(InputStream source) throws IOException;

    PreparedRuleSet compile(ClassificationConfig config);
}
