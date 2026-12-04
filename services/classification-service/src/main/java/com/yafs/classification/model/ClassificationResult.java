package com.yafs.classification.model;

/**
 * Classification result before it is written to the enriched transaction event.
 *
 * @param categoryId stable ID of the assigned category
 * @param merchantNormalized normalized or canonical counterparty name, or {@code null} if absent
 * @param ruleId matching rule ID, or {@code null} for the fallback category
 */
public record ClassificationResult(String categoryId, String merchantNormalized, String ruleId) {}
