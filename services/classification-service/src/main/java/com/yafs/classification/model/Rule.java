package com.yafs.classification.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.yafs.classification.model.ClassificationAdminRequests.CounterpartyCondition;
import com.yafs.classification.model.ClassificationAdminRequests.CounterpartyPhrasesCondition;
import com.yafs.classification.model.ClassificationAdminRequests.PurposeCondition;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.yafs.classification.model.ClassificationAdminRequests.COUNTERPARTY_PHRASES_DESCRIPTION;
import static com.yafs.classification.model.ClassificationAdminRequests.NON_BLANK;
import static com.yafs.classification.model.ClassificationAdminRequests.RESOURCE_ID;

/**
 * A prioritized classification rule. All specified conditions must match and at least one text
 * condition is required.
 *
 * @param id stable rule identifier
 * @param categoryId active category assigned by the rule
 * @param priority unique positive priority, with larger values taking precedence
 * @param counterpartyEquals optional exact comparison after counterparty normalization
 * @param counterpartyContainsPhrases optional nonempty list of alternative counterparty phrases
 * @param purposeContainsPhrase optional literal phrase matched at word boundaries
 * @param amountDirection optional amount direction of {@code negative}, {@code zero}, or {@code
 *         positive}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"id", "categoryId", "priority", "counterpartyEquals", "counterpartyContainsPhrases",
        "purposeContainsPhrase", "amountDirection"})
@Schema(requiredProperties = {"id", "categoryId", "priority"},
        anyOf = {CounterpartyCondition.class, CounterpartyPhrasesCondition.class, PurposeCondition.class},
        description = "All supplied conditions must match. At least one text condition is required. "
                + "The highest matching priority wins and the destination category must be active.",
        example = """
                {"id":"merchant-groceries","categoryId":"groceries","priority":235,
                 "counterpartyContainsPhrases":["REWE","ALDI NORD","ALDI SÜD","EDEKA"]}
                """)
public record Rule(
        @Schema(pattern = RESOURCE_ID) String id,
        @Schema(pattern = RESOURCE_ID) String categoryId,
        @Schema(minimum = "1") Integer priority,
        @Schema(minLength = 1, pattern = NON_BLANK) String counterpartyEquals,
        @ArraySchema(minItems = 1, schema = @Schema(minLength = 1, pattern = NON_BLANK),
                arraySchema = @Schema(description = COUNTERPARTY_PHRASES_DESCRIPTION))
        List<String> counterpartyContainsPhrases,
        @Schema(minLength = 1, pattern = NON_BLANK) String purposeContainsPhrase,
        @Schema(allowableValues = {"positive", "negative", "zero"}) String amountDirection) {

    /**
     * Creates a rule with a defensive copy of the phrase list. The compiler validates its entries
     * before the rule can become active.
     */
    public Rule {
        if (counterpartyContainsPhrases != null) {
            counterpartyContainsPhrases = Collections.unmodifiableList(new ArrayList<>(counterpartyContainsPhrases));
        }
    }

    /**
     * Creates a rule using only the original conditions.
     *
     * @param id stable rule identifier
     * @param categoryId active destination category
     * @param priority unique positive priority
     * @param counterpartyEquals optional exact counterparty
     * @param purposeContainsPhrase optional phrase in the payment purpose
     * @param amountDirection optional amount direction
     */
    public Rule(String id, String categoryId, Integer priority, String counterpartyEquals,
                String purposeContainsPhrase, String amountDirection) {
        this(id, categoryId, priority, counterpartyEquals, null, purposeContainsPhrase, amountDirection);
    }
}
