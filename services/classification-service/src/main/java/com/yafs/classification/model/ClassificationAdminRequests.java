package com.yafs.classification.model;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** OpenAPI request schemas for the JSON objects parsed by the administration controller. */
public final class ClassificationAdminRequests {
    /** Format of a resource ID in the classification catalog. */
    public static final String RESOURCE_ID = "^[a-z0-9][a-z0-9_-]*$";
    /** Requires at least one non-whitespace character. */
    public static final String NON_BLANK = "\\S";
    /** Semantics shared by the request and response schemas for a counterparty phrase list. */
    static final String COUNTERPARTY_PHRASES_DESCRIPTION =
            "Any listed phrase can match at word boundaries in the normalized counterparty after alias resolution.";

    /** Prevents construction of this namespace for request schemas. */
    private ClassificationAdminRequests() {
    }

    /**
     * Fields accepted when creating a category.
     *
     * @param id stable category identifier
     * @param displayName human-readable category name
     */
    @Schema(requiredProperties = {"id", "displayName"})
    public record CreateCategory(
            @Schema(pattern = RESOURCE_ID) String id,
            @Schema(minLength = 1, pattern = NON_BLANK) String displayName) {}

    /**
     * Fields accepted when replacing a category's display name.
     *
     * @param displayName new human-readable category name
     */
    @Schema(requiredProperties = "displayName")
    public record CategoryValues(@Schema(minLength = 1, pattern = NON_BLANK) String displayName) {}

    /**
     * Fields accepted when replacing a classification rule.
     *
     * @param categoryId active destination category
     * @param priority unique positive priority, with larger values first
     * @param counterpartyEquals optional exact normalized counterparty
     * @param counterpartyContainsPhrases optional nonempty list of alternative counterparty phrases
     * @param purposeContainsPhrase optional literal phrase matched at word boundaries
     * @param amountDirection optional sign of the booking amount
     */
    @Schema(requiredProperties = {"categoryId", "priority"},
            anyOf = {CounterpartyCondition.class, CounterpartyPhrasesCondition.class, PurposeCondition.class},
            description = "All supplied conditions must match. At least one text condition is required. "
                    + "The highest matching priority wins and the destination category must be active.")
    public record RuleValues(
            @Schema(pattern = RESOURCE_ID) String categoryId,
            @Schema(minimum = "1") Integer priority,
            @Schema(minLength = 1, pattern = NON_BLANK) String counterpartyEquals,
            @ArraySchema(minItems = 1, schema = @Schema(minLength = 1, pattern = NON_BLANK),
                    arraySchema = @Schema(description = COUNTERPARTY_PHRASES_DESCRIPTION))
            List<String> counterpartyContainsPhrases,
            @Schema(minLength = 1, pattern = NON_BLANK) String purposeContainsPhrase,
            @Schema(allowableValues = {"positive", "negative", "zero"}) String amountDirection) {}

    /**
     * Schema alternative requiring a counterparty condition.
     *
     * @param counterpartyEquals required exact normalized counterparty
     */
    @Schema(requiredProperties = "counterpartyEquals")
    public record CounterpartyCondition(
            @Schema(minLength = 1, pattern = NON_BLANK) String counterpartyEquals) {}

    /**
     * Schema alternative requiring at least one counterparty phrase.
     *
     * @param counterpartyContainsPhrases required nonempty list of alternative counterparty phrases
     */
    @Schema(requiredProperties = "counterpartyContainsPhrases")
    public record CounterpartyPhrasesCondition(
            @ArraySchema(minItems = 1, schema = @Schema(minLength = 1, pattern = NON_BLANK))
            List<String> counterpartyContainsPhrases) {}

    /**
     * Schema alternative requiring a payment-purpose condition.
     *
     * @param purposeContainsPhrase required literal phrase matched at word boundaries
     */
    @Schema(requiredProperties = "purposeContainsPhrase")
    public record PurposeCondition(
            @Schema(minLength = 1, pattern = NON_BLANK) String purposeContainsPhrase) {}

    /**
     * Fields accepted when replacing a counterparty alias.
     *
     * @param name counterparty name matched by the alias
     * @param canonicalName name used to group equivalent counterparties
     */
    @Schema(requiredProperties = {"name", "canonicalName"},
            description = "The normalized source name is unique in the rule set.")
    public record AliasValues(
            @Schema(minLength = 1, pattern = NON_BLANK) String name,
            @Schema(minLength = 1, pattern = NON_BLANK) String canonicalName) {}
}
