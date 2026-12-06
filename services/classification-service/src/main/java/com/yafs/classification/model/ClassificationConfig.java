package com.yafs.classification.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.yafs.classification.model.ClassificationAdminRequests.CounterpartyCondition;
import com.yafs.classification.model.ClassificationAdminRequests.PurposeCondition;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import static com.yafs.classification.model.ClassificationAdminRequests.NON_BLANK;
import static com.yafs.classification.model.ClassificationAdminRequests.RESOURCE_ID;

/**
 * Transfer representation of the complete classification configuration.
 *
 * @param categories category definitions, including the fallback
 * @param rules rules that target active categories
 * @param aliases exact-name aliases for counterparties
 */
@JsonPropertyOrder({"categories", "rules", "aliases"})
@Schema(requiredProperties = {"categories", "rules", "aliases"})
public record ClassificationConfig(List<Category> categories, List<Rule> rules, List<Alias> aliases) {
    /**
     * A category definition with a stable identifier and a lifecycle status.
     *
     * @param id stable category identifier
     * @param displayName human-readable category name
     * @param status {@code active} or {@code retired}
     */
    @JsonPropertyOrder({"id", "displayName", "status"})
    @Schema(requiredProperties = {"id", "displayName", "status"})
    public record Category(
            @Schema(pattern = RESOURCE_ID) String id,
            @Schema(minLength = 1, pattern = NON_BLANK) String displayName,
            @Schema(allowableValues = {"active", "retired"}) String status) {}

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
    @Schema(requiredProperties = {"id", "categoryId", "priority"},
            anyOf = {CounterpartyCondition.class, PurposeCondition.class},
            description = "All supplied conditions must match. At least one text condition is required. "
                    + "The highest matching priority wins and the destination category must be active.",
            example = """
                    {"id":"paypal-deutsche-bahn","categoryId":"transport","priority":300,
                     "counterpartyEquals":"PayPal","purposeContainsPhrase":"zahlung an deutsche bahn",
                     "amountDirection":"negative"}
                    """)
    public record Rule(
            @Schema(pattern = RESOURCE_ID) String id,
            @Schema(pattern = RESOURCE_ID) String categoryId,
            @Schema(minimum = "1") Integer priority,
            @Schema(minLength = 1, pattern = NON_BLANK) String counterpartyEquals,
            @Schema(minLength = 1, pattern = NON_BLANK) String purposeContainsPhrase,
            @Schema(allowableValues = {"positive", "negative", "zero"}) String amountDirection) {}

    /**
     * Maps an exact normalized counterparty name to a canonical name.
     *
     * @param id stable alias identifier
     * @param name counterparty name matched by the alias
     * @param canonicalName name used to group equivalent counterparties
     */
    @JsonPropertyOrder({"id", "name", "canonicalName"})
    @Schema(requiredProperties = {"id", "name", "canonicalName"},
            description = "The normalized source name is unique in the rule set.")
    public record Alias(
            @Schema(pattern = RESOURCE_ID) String id,
            @Schema(minLength = 1, pattern = NON_BLANK) String name,
            @Schema(minLength = 1, pattern = NON_BLANK) String canonicalName) {}
}
