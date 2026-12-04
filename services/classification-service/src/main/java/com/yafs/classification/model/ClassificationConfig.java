package com.yafs.classification.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

@JsonPropertyOrder({"categories", "rules", "aliases"})
public record ClassificationConfig(List<Category> categories, List<Rule> rules, List<Alias> aliases) {
    @JsonPropertyOrder({"id", "displayName", "status"})
    public record Category(String id, String displayName, String status) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"id", "categoryId", "priority", "counterpartyEquals", "purposeContainsPhrase",
            "amountDirection"})
    public record Rule(String id, String categoryId, Integer priority, String counterpartyEquals,
                       String purposeContainsPhrase, String amountDirection) {}

    @JsonPropertyOrder({"id", "name", "canonicalName"})
    public record Alias(String id, String name, String canonicalName) {}
}
