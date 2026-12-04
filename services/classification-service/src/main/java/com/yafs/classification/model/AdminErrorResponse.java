package com.yafs.classification.model;

/**
 * Structured error returned by the classification administration API.
 *
 * @param code stable machine-readable error code
 * @param message human-readable explanation
 */
public record AdminErrorResponse(String code, String message) {}
