package com.yafs.classification.model;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Structured error returned by the classification administration API.
 *
 * @param code stable machine-readable error code
 * @param message human-readable explanation
 */
@Schema(requiredProperties = {"code", "message"})
public record AdminErrorResponse(String code, String message) {}
