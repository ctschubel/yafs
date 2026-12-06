package com.yafs.classification.model;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.swagger.v3.oas.annotations.media.Schema;

import static com.yafs.classification.model.ClassificationAdminRequests.NON_BLANK;
import static com.yafs.classification.model.ClassificationAdminRequests.RESOURCE_ID;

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
