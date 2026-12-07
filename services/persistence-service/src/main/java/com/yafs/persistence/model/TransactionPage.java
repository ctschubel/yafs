package com.yafs.persistence.model;

import java.util.List;

/**
 * Contains part of a transaction query result along with the total number of matches.
 *
 * @param items transactions on the requested page, in query order
 * @param page requested zero-based index
 * @param size requested maximum page size
 * @param totalElements number of transactions matching all filters across all pages
 */
public record TransactionPage(List<Transaction> items, int page, int size, long totalElements) {
    /**
     * Creates a page and copies its items in their original order.
     *
     * @throws NullPointerException if the item list or one of its entries is null
     */
    public TransactionPage {
        items = List.copyOf(items);
    }
}
