package com.yafs.persistence.model.rest;

import com.yafs.persistence.model.TransactionPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Exposes one ordered page of transactions and the total size of the query result.
 *
 * @param items transactions on this page in query order
 * @param page the zero-based page index
 * @param size the maximum page size requested by the caller
 * @param totalElements the number of matches across all pages
 */
@Schema(name = "BookingPage", requiredProperties = {"items", "page", "size", "totalElements"})
public record TransactionPageResponse(
        List<TransactionResponse> items,
        @Schema(minimum = "0") int page,
        @Schema(minimum = "1", maximum = "100") int size,
        @Schema(minimum = "0", description = "Total matches for the user and filters across all pages.")
        long totalElements) {

    /**
     * Converts a result page to its HTTP representation in the original order.
     *
     * @param result the page returned by the repository
     * @return the response with converted entries and original pagination metadata
     */
    public static TransactionPageResponse from(TransactionPage result) {
        return new TransactionPageResponse(result.items().stream().map(TransactionResponse::from).toList(),
                result.page(), result.size(), result.totalElements());
    }
}
