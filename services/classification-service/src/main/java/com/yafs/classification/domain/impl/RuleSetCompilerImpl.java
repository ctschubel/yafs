package com.yafs.classification.domain.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationConfig.Alias;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.model.ClassificationConfig.Rule;
import com.yafs.classification.model.ConfigValidationException;
import com.yafs.classification.domain.impl.PreparedRuleSetImpl.CanonicalCounterparty;
import com.yafs.classification.domain.impl.PreparedRuleSetImpl.CompiledRule;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static com.yafs.classification.domain.impl.PreparedRuleSetImpl.FALLBACK_CATEGORY_ID;
import static com.yafs.classification.domain.impl.PreparedRuleSetImpl.normalize;

/** Compiles rules into an immutable snapshot with canonical JSON and a SHA-256 content version. */
public final class RuleSetCompilerImpl implements RuleSetCompiler {
    private static final Pattern RESOURCE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]*");
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .withCoercionConfig(LogicalType.Integer, config -> config
                    .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
            .withCoercionConfig(LogicalType.Textual, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    /** {@inheritDoc} */
    @Override
    public PreparedRuleSet read(InputStream source) throws IOException {
        JsonNode document = JSON.readTree(source);
        for (JsonNode rule : document.path("rules")) {
            for (String condition : List.of("counterpartyEquals", "purposeContainsPhrase", "amountDirection")) {
                if (rule.path(condition).isNull()) {
                    throw invalid("Rule " + condition + " must be a string when supplied");
                }
            }
            JsonNode phrases = rule.path("counterpartyContainsPhrases");
            if (!phrases.isMissingNode() && !phrases.isArray()) {
                throw invalid("Rule counterpartyContainsPhrases must be an array when supplied");
            }
        }
        return compile(JSON.treeToValue(document, ClassificationConfig.class));
    }

    /** {@inheritDoc} */
    @Override
    public PreparedRuleSet compile(ClassificationConfig config) {
        if (config == null || config.categories() == null || config.rules() == null || config.aliases() == null) {
            throw invalid("Configuration requires categories, rules and aliases");
        }

        Map<String, Category> categories = validateCategories(config.categories());
        Map<String, CanonicalCounterparty> aliases = compileAliases(config.aliases());
        List<CompiledRule> rules = compileRules(config.rules(), categories);
        ClassificationConfig canonicalConfig = new ClassificationConfig(
                config.categories().stream().sorted(Comparator.comparing(Category::id)).toList(),
                config.rules().stream().sorted(Comparator.comparing(Rule::id)).toList(),
                config.aliases().stream().sorted(Comparator.comparing(Alias::id)).toList());
        byte[] canonicalJson = encode(canonicalConfig);
        return new PreparedRuleSetImpl(canonicalConfig, sha256(canonicalJson), canonicalJson, aliases, rules);
    }

    /** Indexes unique category IDs and requires an active fallback category. */
    private static Map<String, Category> validateCategories(List<Category> categories) {
        Map<String, Category> byId = new HashMap<>();
        for (Category category : categories) {
            if (category == null) {
                throw invalid("Category must be an object");
            }
            requireId(category.id(), "Category ID");
            requireText(category.displayName(), "Category displayName");
            if (!"active".equals(category.status()) && !"retired".equals(category.status())) {
                throw invalid("Category status must be active or retired");
            }
            if (byId.putIfAbsent(category.id(), category) != null) {
                throw conflict("Duplicate category ID " + category.id());
            }
        }
        Category fallback = byId.get(FALLBACK_CATEGORY_ID);
        if (fallback == null || !"active".equals(fallback.status())) {
            throw conflict("The uncategorized category must remain active");
        }
        return byId;
    }

    /** Normalizes and validates alias keys and assigns a deterministic display name to equivalent targets. */
    private static Map<String, CanonicalCounterparty> compileAliases(List<Alias> aliases) {
        Set<String> ids = new HashSet<>();
        Map<String, String> aliasTargets = new HashMap<>();
        Map<String, String> displayNames = new HashMap<>();
        for (Alias alias : aliases) {
            if (alias == null) {
                throw invalid("Alias must be an object");
            }
            requireUniqueId(alias.id(), "Alias ID", ids);
            String name = requireText(alias.name(), "Alias name");
            String canonical = requireText(alias.canonicalName(), "Alias canonicalName");
            if (aliasTargets.putIfAbsent(name, canonical) != null) {
                throw conflict("Duplicate normalized name for alias " + alias.id());
            }
            displayNames.merge(canonical, alias.canonicalName(),
                    (first, second) -> first.compareTo(second) <= 0 ? first : second);
        }

        Map<String, CanonicalCounterparty> compiled = new HashMap<>();
        aliasTargets.forEach((name, canonical) ->
                compiled.put(name, new CanonicalCounterparty(displayNames.get(canonical), canonical)));
        displayNames.forEach((canonical, displayName) ->
                compiled.putIfAbsent(canonical, new CanonicalCounterparty(displayName, canonical)));
        return compiled;
    }

    /**
     * Validates rule conditions, active category references, and unique priorities before sorting rules
     * for matching.
     */
    private static List<CompiledRule> compileRules(List<Rule> rules, Map<String, Category> categories) {
        Set<String> ids = new HashSet<>();
        Map<Integer, CompiledRule> compiled = new TreeMap<>(Comparator.reverseOrder());
        for (Rule rule : rules) {
            if (rule == null) {
                throw invalid("Rule must be an object");
            }
            requireUniqueId(rule.id(), "Rule ID", ids);
            requireId(rule.categoryId(), "Rule categoryId");
            Category target = categories.get(rule.categoryId());
            if (target == null || !"active".equals(target.status())) {
                throw conflict("Rule " + rule.id() + " requires an active category " + rule.categoryId());
            }
            if (rule.priority() == null || rule.priority() < 1) {
                throw invalid("Rule priority must be a positive integer");
            }
            if (rule.counterpartyEquals() == null && rule.counterpartyContainsPhrases() == null
                    && rule.purposeContainsPhrase() == null) {
                throw invalid("Rule requires at least one text condition");
            }
            String counterparty = rule.counterpartyEquals() == null ? null
                    : requireText(rule.counterpartyEquals(), "Rule counterpartyEquals");
            List<Pattern> counterpartyPhrases = compileCounterpartyPhrases(rule.counterpartyContainsPhrases());
            Pattern purpose = rule.purposeContainsPhrase() == null ? null
                    : compilePhrase(requireText(rule.purposeContainsPhrase(), "Rule purposeContainsPhrase"));
            var compiledRule = new CompiledRule(rule.id(), rule.categoryId(), counterparty, counterpartyPhrases, purpose,
                    amountSign(rule.amountDirection()));
            if (compiled.putIfAbsent(rule.priority(), compiledRule) != null) {
                throw conflict("Duplicate rule priority " + rule.priority());
            }
        }

        return List.copyOf(compiled.values());
    }

    /**
     * Normalizes and compiles the supplied counterparty alternatives. An omitted list yields no
     * condition. A supplied list must contain at least one nonblank phrase.
     */
    private static List<Pattern> compileCounterpartyPhrases(List<String> phrases) {
        if (phrases == null) {
            return List.of();
        }
        if (phrases.isEmpty()) {
            throw invalid("Rule counterpartyContainsPhrases must contain at least one phrase");
        }
        return phrases.stream()
                .map(phrase -> compilePhrase(requireText(phrase, "Rule counterpartyContainsPhrases entry")))
                .toList();
    }

    /** Builds a literal, Unicode-aware phrase pattern that requires a word boundary on either side. */
    private static Pattern compilePhrase(String phrase) {
        return Pattern.compile("(?:^|\\W)" + Pattern.quote(phrase) + "(?!\\w)", Pattern.UNICODE_CHARACTER_CLASS);
    }

    /**
     * Converts a configured amount direction to a numeric sign. A missing direction leaves the sign
     * unrestricted.
     */
    private static Integer amountSign(String direction) {
        if (direction == null) {
            return null;
        }
        return switch (direction) {
            case "negative" -> -1;
            case "zero" -> 0;
            case "positive" -> 1;
            default -> throw invalid("Rule amountDirection must be positive, negative or zero");
        };
    }

    /**
     * Validates that an ID consists of the supported lowercase ASCII characters and starts with a letter
     * or digit.
     */
    private static void requireId(String id, String field) {
        if (id == null || !RESOURCE_ID.matcher(id).matches()) {
            throw invalid(field + " must start with a lowercase ASCII letter or digit and use only a-z, 0-9, _ or -");
        }
    }

    /** Validates an identifier and reserves it in the current set of resource IDs. */
    private static void requireUniqueId(String id, String field, Set<String> ids) {
        requireId(id, field);
        if (!ids.add(id)) {
            throw conflict("Duplicate " + field + " " + id);
        }
    }

    /** Returns normalized text or rejects an absent or blank value. */
    private static String requireText(String text, String field) {
        String normalized = normalize(text);
        if (normalized == null) {
            throw invalid(field + " must contain non-whitespace text");
        }
        return normalized;
    }

    /** Serializes the canonically ordered configuration to JSON bytes. */
    private static byte[] encode(ClassificationConfig config) {
        try {
            return JSON.writeValueAsBytes(config);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not encode the rule set", e);
        }
    }

    /** Computes the lowercase hexadecimal SHA-256 digest of the canonical JSON. */
    private static String sha256(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("The Java runtime does not support SHA-256", e);
        }
    }

    /** Creates a validation failure for malformed configuration content. */
    private static ConfigValidationException invalid(String message) {
        return new ConfigValidationException(message, false);
    }

    /** Creates a validation failure for incompatible configuration entries. */
    private static ConfigValidationException conflict(String message) {
        return new ConfigValidationException(message, true);
    }
}
