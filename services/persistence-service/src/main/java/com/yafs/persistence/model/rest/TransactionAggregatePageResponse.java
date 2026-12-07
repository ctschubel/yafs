package com.yafs.persistence.model.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.yafs.persistence.model.TransactionAggregatePage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * Exposes a page of groups and unpaged totals for a transaction report.
 *
 * @param items groups on the requested page, in report order
 * @param page the zero-based page index
 * @param size the maximum page size requested by the caller
 * @param totalGroups the number of groups across all pages
 * @param totals counts and amounts across all transactions in the report
 */
@Schema(name = "TransactionAggregatePage", requiredProperties = {"items", "page", "size", "totalGroups", "totals"})
public record TransactionAggregatePageResponse(
        List<GroupResponse> items,
        @Schema(minimum = "0") int page,
        @Schema(minimum = "1", maximum = "100") int size,
        @Schema(minimum = "0") long totalGroups,
        TotalsResponse totals) {
    private static final String POSITIVE_OR_ZERO_DECIMAL = "^[0-9]+\\.[0-9]{2,}$";
    private static final String SIGNED_DECIMAL = "^-?[0-9]+\\.[0-9]{2,}$";

    /**
     * Converts a grouped report to its HTTP representation with exact decimal strings.
     *
     * @param report the report returned by the repository
     * @return the response with converted entries and original pagination metadata
     */
    public static TransactionAggregatePageResponse from(TransactionAggregatePage report) {
        return new TransactionAggregatePageResponse(report.items().stream().map(GroupResponse::from).toList(),
                report.page(), report.size(), report.totalGroups(), TotalsResponse.from(report.totals()));
    }

    /**
     * Exposes the grouping key and measures for one group.
     *
     * @param key the stored grouping value, or null for the group of missing values
     * @param count the number of transactions in the group
     * @param income the sum of positive EUR amounts as a decimal string
     * @param expenses the sum of negative EUR amounts as a decimal string
     * @param net the sum of all EUR amounts as a decimal string
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name = "TransactionAggregateGroup", requiredProperties = {"key", "count", "income", "expenses", "net"})
    public record GroupResponse(
            @Schema(nullable = true) String key,
            @Schema(minimum = "0") long count,
            @Schema(pattern = POSITIVE_OR_ZERO_DECIMAL) String income,
            @Schema(pattern = SIGNED_DECIMAL) String expenses,
            @Schema(pattern = SIGNED_DECIMAL) String net) {

        /**
         * Converts a group while preserving its nullable key.
         *
         * @param group the repository group
         * @return the group response with exact decimal amounts
         */
        private static GroupResponse from(TransactionAggregatePage.Group group) {
            var totals = TotalsResponse.from(group.totals());
            return new GroupResponse(group.key(), totals.count(), totals.income(), totals.expenses(), totals.net());
        }
    }

    /**
     * Exposes the counts and amounts for the full selection across all pages.
     *
     * @param count the number of transactions in the selection
     * @param income the sum of positive EUR amounts as a decimal string
     * @param expenses the sum of negative EUR amounts as a decimal string
     * @param net the sum of all EUR amounts as a decimal string
     */
    @Schema(name = "TransactionAggregateTotals", requiredProperties = {"count", "income", "expenses", "net"})
    public record TotalsResponse(
            @Schema(minimum = "0") long count,
            @Schema(pattern = POSITIVE_OR_ZERO_DECIMAL) String income,
            @Schema(pattern = SIGNED_DECIMAL) String expenses,
            @Schema(pattern = SIGNED_DECIMAL) String net) {

        /**
         * Converts totals to exact decimal strings for JSON.
         *
         * @param totals the repository totals
         * @return the serialized count and amounts
         */
        private static TotalsResponse from(TransactionAggregatePage.Totals totals) {
            return new TotalsResponse(totals.count(), decimal(totals.income()),
                    decimal(totals.expenses()), decimal(totals.net()));
        }
    }

    /**
     * Formats an exact amount as a plain decimal with at least two fractional digits.
     *
     * @param amount the exact EUR sum
     * @return the decimal notation retaining any additional fractional precision
     */
    private static String decimal(BigDecimal amount) {
        return amount.setScale(Math.max(2, amount.scale())).toPlainString();
    }
}
