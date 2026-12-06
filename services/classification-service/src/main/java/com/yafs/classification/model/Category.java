package com.yafs.classification.model;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.swagger.v3.oas.annotations.media.Schema;

import static com.yafs.classification.model.ClassificationAdminRequests.NON_BLANK;
import static com.yafs.classification.model.ClassificationAdminRequests.RESOURCE_ID;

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
