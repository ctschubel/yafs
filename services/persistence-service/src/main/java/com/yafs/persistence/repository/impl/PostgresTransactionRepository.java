package com.yafs.persistence.repository.impl;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import com.yafs.persistence.model.Transaction;
import com.yafs.persistence.model.TransactionKey;
import com.yafs.persistence.model.TransactionPage;
import com.yafs.persistence.model.TransactionQuery;
import com.yafs.persistence.repository.TransactionRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores transactions in PostgreSQL and maps JDBC rows to the domain model.
 */
@Repository
class PostgresTransactionRepository implements TransactionRepository {

    private static final String INSERT = """
            INSERT INTO bookings (
                user_id, account_iban, transaction_id, booking_date, amount, currency,
                counterparty_name, purpose, merchant_normalized, category, is_recurring,
                classification_config_version, classification_rule_id, stored_at
            ) VALUES (
                :userId, :accountIban, :transactionId, DATE '1970-01-01' + :bookingEpochDay, :amount, :currency,
                :counterpartyName, :purpose, :merchantNormalized, :category, :recurring,
                :classificationConfigVersion, :classificationRuleId, :storedAt
            )
            ON CONFLICT ON CONSTRAINT bookings_identity DO NOTHING
            """;

    private static final String SELECT_TRANSACTIONS = """
            SELECT user_id, account_iban, transaction_id, booking_date - DATE '1970-01-01' AS booking_epoch_day,
                   amount, currency, counterparty_name, purpose, merchant_normalized, category, is_recurring,
                   classification_config_version, classification_rule_id, stored_at
            FROM bookings
            """;

    private static final String SELECT_BY_ID = SELECT_TRANSACTIONS + """
            WHERE user_id = :userId AND account_iban = :accountIban AND transaction_id = :transactionId
            """;

    private static final String PAGE_FILTER = """
            WHERE user_id = :userId
              AND (:accountIban IS NULL OR account_iban = :accountIban)
              AND (:fromEpochDay IS NULL OR booking_date >= DATE '1970-01-01' + :fromEpochDay)
              AND (:toEpochDay IS NULL OR booking_date <= DATE '1970-01-01' + :toEpochDay)
            """;

    private static final String SELECT_PAGE = SELECT_TRANSACTIONS + PAGE_FILTER + """
            ORDER BY booking_date DESC, account_iban ASC, transaction_id ASC
            LIMIT :size OFFSET :offset
            """;

    private static final String COUNT_MATCHES = "SELECT COUNT(*) FROM bookings\n" + PAGE_FILTER;

    private final JdbcClient jdbc;

    /**
     * Creates the adapter for reading and writing transactions through the configured PostgreSQL data source.
     *
     * @param jdbc the Spring JDBC client for the data source
     */
    PostgresTransactionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Spring commits the dedicated transaction before returning control to the caller.
     * A statement or commit failure is propagated so the caller can retry the insert.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean insertIfAbsent(Transaction transaction) {
        var key = transaction.key();
        return jdbc.sql(INSERT)
                .param("userId", key.userId())
                .param("accountIban", key.accountIban())
                .param("transactionId", key.transactionId())
                .param("bookingEpochDay", toEpochDay(transaction.bookingDate()), Types.INTEGER)
                .param("amount", transaction.amount())
                .param("currency", transaction.currency())
                .param("counterpartyName", transaction.counterpartyName(), Types.VARCHAR)
                .param("purpose", transaction.purpose(), Types.VARCHAR)
                .param("merchantNormalized", transaction.merchantNormalized())
                .param("category", transaction.category())
                .param("recurring", transaction.isRecurring())
                .param("classificationConfigVersion", transaction.classificationConfigVersion(), Types.VARCHAR)
                .param("classificationRuleId", transaction.classificationRuleId(), Types.VARCHAR)
                .param("storedAt", transaction.storedAt().atOffset(ZoneOffset.UTC))
                .update() == 1;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<Transaction> findById(TransactionKey id) {
        return jdbc.sql(SELECT_BY_ID)
                .param("userId", id.userId())
                .param("accountIban", id.accountIban())
                .param("transactionId", id.transactionId())
                .query(PostgresTransactionRepository::mapTransaction)
                .optional();
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TransactionPage findAll(TransactionQuery query) {
        var parameters = new MapSqlParameterSource("userId", query.userId())
                .addValue("accountIban", query.accountIban(), Types.VARCHAR)
                .addValue("fromEpochDay", toEpochDay(query.from()), Types.INTEGER)
                .addValue("toEpochDay", toEpochDay(query.to()), Types.INTEGER)
                .addValue("size", query.size())
                .addValue("offset", (long) query.page() * query.size());
        var items = jdbc.sql(SELECT_PAGE).paramSource(parameters).query(PostgresTransactionRepository::mapTransaction)
                .list();
        long total = jdbc.sql(COUNT_MATCHES).paramSource(parameters).query(Long.class).single();
        return new TransactionPage(items, query.page(), query.size(), total);
    }

    /**
     * Reconstructs a stored transaction with the exact booking date, amount, and enrichment.
     *
     * @param row the JDBC row positioned at the stored transaction
     * @param rowNumber the index of the row in the result
     * @return the transaction represented by the row
     * @throws SQLException if a required column cannot be read
     */
    private static Transaction mapTransaction(ResultSet row, int rowNumber) throws SQLException {
        var key = new TransactionKey(row.getString("user_id"), row.getString("account_iban"),
                row.getString("transaction_id"));
        return new Transaction(key, LocalDate.ofEpochDay(row.getInt("booking_epoch_day")),
                row.getBigDecimal("amount"), row.getString("currency"), row.getString("counterparty_name"),
                row.getString("purpose"), row.getString("merchant_normalized"), row.getString("category"),
                row.getBoolean("is_recurring"), row.getString("classification_config_version"),
                row.getString("classification_rule_id"), row.getObject("stored_at", OffsetDateTime.class).toInstant());
    }

    /**
     * Converts a booking date to an epoch day for lossless JDBC transport.
     *
     * @param date the booking date bound, or null for an open bound
     * @return the corresponding epoch day, or null for an open bound
     * @throws ArithmeticException if the epoch day does not fit in an integer
     */
    private static Integer toEpochDay(LocalDate date) {
        return date == null ? null : Math.toIntExact(date.toEpochDay());
    }
}
