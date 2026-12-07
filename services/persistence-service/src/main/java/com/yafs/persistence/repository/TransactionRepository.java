package com.yafs.persistence.repository;

import com.yafs.persistence.model.BookingListOptions;
import com.yafs.persistence.model.ReportingQuery;
import com.yafs.persistence.model.Transaction;
import com.yafs.persistence.model.TransactionAggregatePage;
import com.yafs.persistence.model.TransactionGrouping;
import com.yafs.persistence.model.TransactionKey;
import com.yafs.persistence.model.TransactionPage;
import com.yafs.persistence.model.TransactionQuery;

import java.util.Optional;

/** Provides insertion, user-scoped reads, and cross-user reporting for stored transactions. */
public interface TransactionRepository {
    /**
     * Atomically deduplicates transactions by their full {@link TransactionKey}, which comprises
     * the user ID, own account IBAN, and CSV row hash. Implementations must allow at most one
     * insert for a given key, even across concurrent calls. A duplicate preserves all stored
     * values, including the first enrichment and processing time, even if its payload differs.
     *
     * @param transaction validated transaction to insert
     * @return {@code true} if this call inserted the transaction, or {@code false} if the key
     *         already existed. Either result confirms that the operation has completed and the
     *         transaction for that key is durably stored
     * @throws RuntimeException if the operation cannot complete or its durable outcome cannot be confirmed
     */
    boolean insertIfAbsent(Transaction transaction);

    /**
     * Retrieves the transaction for a full user, account, and CSV row hash key.
     *
     * @param id the full transaction key
     * @return the transaction, or an empty optional if the key has no match
     * @throws RuntimeException if the database cannot complete the read
     */
    Optional<Transaction> findById(TransactionKey id);

    /**
     * Retrieves a page in descending transaction-date order, then ascending IBAN and row hash order.
     * The items and total count describe the same database snapshot.
     *
     * @param query user, optional filters, and requested page
     * @return page with the total number of matching transactions and any items at the requested offset
     * @throws RuntimeException if the database cannot complete the read
     */
    TransactionPage findAll(TransactionQuery query);

    /**
     * Retrieves a cross-user page in the selected order, then ascending full key order.
     * The items and total count describe the same database snapshot.
     *
     * @param query optional filters and requested page
     * @param options amount direction and primary sort order
     * @return the requested page and total matches across all pages
     * @throws RuntimeException if the database cannot complete the read
     */
    TransactionPage findForReport(ReportingQuery query, BookingListOptions options);

    /**
     * Groups the same cross-user selection as the reporting list and sums exact signed amounts.
     * The groups and totals describe the same database snapshot, including with an empty page.
     *
     * @param query optional filters and requested page of groups
     * @param grouping the field used to assign a transaction to its group
     * @return the requested page of groups, the number of groups, and unpaged transaction totals
     * @throws RuntimeException if the database cannot complete the read
     */
    TransactionAggregatePage aggregateForReport(ReportingQuery query, TransactionGrouping grouping);
}
