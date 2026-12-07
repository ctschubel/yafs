package com.yafs.persistence.model;

import java.time.LocalDate;

/**
 * Selects stored transactions across all users for a list or grouped report.
 *
 * @param accountIban normalized own-account IBAN, or null for all accounts
 * @param from inclusive first booking day, or null for an open start
 * @param to inclusive last booking day, or null for an open end
 * @param search text whose whitespace-delimited terms must each match, or null for no search
 * @param allowTypos whether eligible terms may match a whole word within one edit
 * @param uncategorizedOnly whether to select only the stored uncategorized category
 * @param page zero-based page index
 * @param size maximum number of transactions or groups on the page, from 1 through 100
 */
public record ReportingQuery(String accountIban, LocalDate from, LocalDate to, String search, boolean allowTypos,
                             boolean uncategorizedOnly, int page, int size) {
    /**
     * Creates a query with valid filters and a representable page offset.
     *
     * @throws IllegalArgumentException if a filter or the pagination is invalid
     */
    public ReportingQuery {
        TransactionQuery.requireValidFilters(accountIban, from, to, page, size);
        if (search != null && search.indexOf(0) >= 0) {
            throw new IllegalArgumentException("q must not contain a NUL character.");
        }
    }
}
