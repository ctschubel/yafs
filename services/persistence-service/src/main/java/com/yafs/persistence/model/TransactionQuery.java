package com.yafs.persistence.model;

import java.time.LocalDate;

/**
 * Selects one page of transactions for a user, optionally by own account and transaction dates.
 *
 * @param userId identifier of the user whose transactions are selected
 * @param accountIban normalized own-account IBAN, or null for all accounts of the user
 * @param from inclusive first booking day, or null for an open start
 * @param to inclusive last booking day, or null for an open end
 * @param page zero-based page index
 * @param size maximum number of transactions per page, from 1 through 100
 */
public record TransactionQuery(String userId, String accountIban, LocalDate from, LocalDate to, int page, int size) {
    /**
     * Creates a query with valid filters and an offset representable by the repository.
     *
     * @throws IllegalArgumentException if the user, account, date range, or pagination is invalid
     */
    public TransactionQuery {
        TransactionKey.requireUserId(userId);
        requireValidFilters(accountIban, from, to, page, size);
    }

    /**
     * Validates the optional filters and pagination shared by transaction queries.
     *
     * @param accountIban normalized own-account IBAN, or null for all accounts
     * @param from inclusive first booking day, or null for an open start
     * @param to inclusive last booking day, or null for an open end
     * @param page zero-based page index
     * @param size maximum number of items on the page, from 1 through 100
     * @throws IllegalArgumentException if the account, date range, or pagination is invalid
     */
    static void requireValidFilters(String accountIban, LocalDate from, LocalDate to, int page, int size) {
        if (accountIban != null) {
            TransactionKey.requireAccountIban(accountIban);
        }
        requireBookingDate(from);
        requireBookingDate(to);
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be later than to.");
        }
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid page or size.");
        }
    }

    /**
     * Checks the supported year range of an optional booking date boundary.
     *
     * @param value inclusive boundary, or null for an open end of the range
     * @throws IllegalArgumentException if the boundary has a year outside 0000 through 9999
     */
    private static void requireBookingDate(LocalDate value) {
        if (value != null && (value.getYear() < 0 || value.getYear() > 9999)) {
            throw new IllegalArgumentException("Expected a four-digit booking year.");
        }
    }
}
