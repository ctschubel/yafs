package com.yafs.classification.domain.impl;

import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationResult;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class PreparedRuleSetImpl implements PreparedRuleSet {
    static final String FALLBACK_CATEGORY_ID = "uncategorized";

    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern OUTER_SPACES = Pattern.compile("^ | $");

    private final ClassificationConfig config;
    private final String version;
    private final byte[] canonicalJson;
    private final Map<String, CanonicalCounterparty> aliases;
    private final List<CompiledRule> rules;

    PreparedRuleSetImpl(ClassificationConfig config, String version, byte[] canonicalJson,
                        Map<String, CanonicalCounterparty> aliases, List<CompiledRule> rules) {
        this.config = config;
        this.version = version;
        this.canonicalJson = canonicalJson.clone();
        this.aliases = Map.copyOf(aliases);
        this.rules = List.copyOf(rules);
    }

    @Override
    public ClassificationConfig config() {
        return config;
    }

    @Override
    public String version() {
        return version;
    }

    @Override
    public byte[] canonicalJson() {
        return canonicalJson.clone();
    }

    @Override
    public ClassificationResult classify(String counterpartyName, String purpose, BigDecimal amount) {
        String normalizedName = normalize(counterpartyName);
        CanonicalCounterparty alias = normalizedName == null ? null : aliases.get(normalizedName);
        String compareName = alias == null ? normalizedName : alias.compareName();
        String merchantNormalized = alias == null ? normalizedName : alias.displayName();
        String normalizedPurpose = normalize(purpose);
        int amountSign = amount.signum();

        for (CompiledRule rule : rules) {
            if (rule.matches(compareName, normalizedPurpose, amountSign)) {
                return new ClassificationResult(rule.categoryId(), merchantNormalized, rule.id());
            }
        }
        return new ClassificationResult(FALLBACK_CATEGORY_ID, merchantNormalized, null);
    }

    static String normalize(String text) {
        if (text == null) {
            return null;
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        String collapsed = WHITESPACE.matcher(normalized).replaceAll(" ");
        String trimmed = OUTER_SPACES.matcher(collapsed).replaceAll("");
        return trimmed.isEmpty() ? null : trimmed;
    }

    record CanonicalCounterparty(String displayName, String compareName) {}

    record CompiledRule(String id, String categoryId, String counterparty, Pattern purpose, Integer amountSign) {
        boolean matches(String compareName, String normalizedPurpose, int compareAmountSign) {
            return (counterparty == null || counterparty.equals(compareName))
                    && (purpose == null || normalizedPurpose != null && purpose.matcher(normalizedPurpose).find())
                    && (amountSign == null || amountSign == compareAmountSign);
        }
    }
}
