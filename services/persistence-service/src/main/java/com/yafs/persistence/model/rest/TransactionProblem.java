package com.yafs.persistence.model.rest;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Describes a transaction request failure using HTTP problem details.
 *
 * @param type URI identifying the type of problem
 * @param title standard HTTP status phrase
 * @param status numeric HTTP status
 * @param detail description of the specific failure
 * @param instance URI reference for the request path
 */
@Schema(name = "Problem", requiredProperties = {"type", "title", "status", "detail"})
public record TransactionProblem(
        @Schema(format = "uri", example = "about:blank") String type,
        @Schema(example = "Bad Request") String title,
        @Schema(example = "400") int status,
        String detail,
        @Schema(format = "uri-reference") String instance) {
}
