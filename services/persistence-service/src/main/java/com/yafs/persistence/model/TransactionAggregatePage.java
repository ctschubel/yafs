package com.yafs.persistence.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Contains part of a grouped report and the totals for all selected transactions.
 *
 * @param items groups on the requested page, in report order
 * @param page requested zero-based page index
 * @param size requested maximum page size
 * @param totalGroups number of matching groups across all pages
 * @param totals counts and amounts for all matching transactions
 */
public record TransactionAggregatePage(List<Group> items, int page, int size, long totalGroups, Totals totals) {
    /**
     * Creates a grouped report and copies its items in their original order.
     *
     * @throws NullPointerException if the item list or one of its entries is null
     */
    public TransactionAggregatePage {
        items = List.copyOf(items);
    }

    /**
     * Contains one reporting group's key and measures.
     *
     * @param key stored grouping value, or null for the group of missing values
     * @param totals counts and amounts for all transactions in the group
     */
    public record Group(String key, Totals totals) {
    }

    /**
     * Counts transactions and sums their signed EUR amounts.
     *
     * @param count number of transactions, including those with zero amounts
     * @param income sum of positive amounts, or zero
     * @param expenses sum of negative amounts, or zero
     * @param net sum of all amounts, or zero
     */
    public record Totals(long count, BigDecimal income, BigDecimal expenses, BigDecimal net) {
    }
}
