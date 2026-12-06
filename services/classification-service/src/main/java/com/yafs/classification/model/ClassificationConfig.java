package com.yafs.classification.model;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Transfer representation of the complete classification configuration.
 *
 * @param categories category definitions, including the fallback
 * @param rules rules that target active categories
 * @param aliases exact-name aliases for counterparties
 */
@JsonPropertyOrder({"categories", "rules", "aliases"})
@Schema(requiredProperties = {"categories", "rules", "aliases"})
public record ClassificationConfig(List<Category> categories, List<Rule> rules, List<Alias> aliases) {}
