package com.yafs.classification.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * Transfer representation of the complete classification configuration.
 *
 * @param categories category definitions, including the fallback
 * @param rules rules that target active categories
 * @param aliases exact-name aliases for counterparties
 */
@JsonPropertyOrder({"categories", "rules", "aliases"})
public record ClassificationConfig(List<Category> categories, List<Rule> rules, List<Alias> aliases) {
    /**
     * A category definition with a stable identifier and a lifecycle status.
     *
     * @param id stable category identifier
     * @param displayName human-readable category name
     * @param status {@code active} or {@code retired}
     */
    @JsonPropertyOrder({"id", "displayName", "status"})
    public record Category(String id, String displayName, String status) {}

    /**
     * A prioritized classification rule. All specified conditions must match and at least one text
     * condition is required.
     *
     * @param id stable rule identifier
     * @param categoryId active category assigned by the rule
     * @param priority unique positive priority, with larger values taking precedence
     * @param counterpartyEquals optional exact comparison after counterparty normalization
     * @param purposeContainsPhrase optional literal phrase matched at word boundaries
     * @param amountDirection optional amount direction of {@code negative}, {@code zero}, or {@code
     *         positive}
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"id", "categoryId", "priority", "counterpartyEquals", "purposeContainsPhrase",
            "amountDirection"})
    public record Rule(String id, String categoryId, Integer priority, String counterpartyEquals,
                       String purposeContainsPhrase, String amountDirection) {}

    /**
     * Maps an exact normalized counterparty name to a canonical name.
     *
     * @param id stable alias identifier
     * @param name counterparty name matched by the alias
     * @param canonicalName name used to group equivalent counterparties
     */
    @JsonPropertyOrder({"id", "name", "canonicalName"})
    public record Alias(String id, String name, String canonicalName) {}
}
