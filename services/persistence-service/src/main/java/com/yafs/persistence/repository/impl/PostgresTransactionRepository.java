package com.yafs.persistence.repository.impl;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Optional;

import com.yafs.persistence.model.BookingListOptions;
import com.yafs.persistence.model.ReportingQuery;
import com.yafs.persistence.model.Transaction;
import com.yafs.persistence.model.TransactionAggregatePage;
import com.yafs.persistence.model.TransactionGrouping;
import com.yafs.persistence.model.TransactionKey;
import com.yafs.persistence.model.TransactionPage;
import com.yafs.persistence.model.TransactionQuery;
import com.yafs.persistence.repository.TransactionRepository;
import org.springframework.dao.DataAccessException;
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

    private static final String ACCOUNT_AND_DATE_FILTER = """
              AND (:accountIban IS NULL OR account_iban = :accountIban)
              AND (:fromEpochDay IS NULL OR booking_date >= DATE '1970-01-01' + :fromEpochDay)
              AND (:toEpochDay IS NULL OR booking_date <= DATE '1970-01-01' + :toEpochDay)
            """;

    private static final String PAGE_FILTER = "WHERE user_id = :userId\n" + ACCOUNT_AND_DATE_FILTER;

    private static final String SELECT_PAGE = SELECT_TRANSACTIONS + PAGE_FILTER + """
            ORDER BY booking_date DESC, account_iban ASC, transaction_id ASC
            LIMIT :size OFFSET :offset
            """;

    private static final String COUNT_MATCHES = "SELECT COUNT(*) FROM bookings\n" + PAGE_FILTER;

    // Unicode White_Space in PostgreSQL's regular expression syntax.
    private static final String WHITESPACE = "[\\u0009-\\u000D\\u0020\\u0085\\u00A0\\u1680\\u2000-\\u200A"
            + "\\u2028\\u2029\\u202F\\u205F\\u3000]";

    private static final String REPORTING_SEARCH_TERMS = """
            WITH search_terms AS (
                SELECT lower(term) AS term, :allowTypos AND term ~ '^[[:alnum:]]{4,}$' AS fuzzy
                FROM regexp_split_to_table(:search, :whitespace || '+') AS terms(term)
                WHERE term <> ''
            )
            """;

    private static final String REPORTING_FILTER = "WHERE TRUE\n" + ACCOUNT_AND_DATE_FILTER + """
              AND (NOT :uncategorizedOnly OR category = 'uncategorized')
              AND NOT EXISTS (
                  SELECT 1
                  FROM search_terms,
                       LATERAL (SELECT lower(concat_ws(' ', counterparty_name, merchant_normalized, purpose)) AS text)
                           AS haystack
                  WHERE CASE
                      WHEN strpos(haystack.text, search_terms.term) > 0 THEN FALSE
                      WHEN search_terms.fuzzy THEN NOT EXISTS (
                          SELECT 1
                          FROM regexp_split_to_table(haystack.text, '[^[:alnum:]]+') AS words(word)
                          WHERE yafs_within_one_edit(search_terms.term, word)
                      )
                      ELSE TRUE
                  END
              )
            """;

    private static final String REPORTING_LIST_FILTER = REPORTING_FILTER + """
              AND (:flow = 'ALL' OR (:flow = 'EXPENSES' AND amount < 0) OR (:flow = 'INCOME' AND amount > 0))
            """;
    private static final String SELECT_REPORTING_PAGE = REPORTING_SEARCH_TERMS + SELECT_TRANSACTIONS + REPORTING_LIST_FILTER;
    private static final String COUNT_REPORTING_MATCHES =
            REPORTING_SEARCH_TERMS + "SELECT COUNT(*) FROM bookings\n" + REPORTING_LIST_FILTER;

    private static final String REPORTING_GROUP_INPUT = REPORTING_SEARCH_TERMS + """
            , selected AS (
                SELECT (CASE :groupBy
                            WHEN 'CATEGORY' THEN category
                            WHEN 'COUNTERPARTY' THEN NULLIF(merchant_normalized, '')
                            WHEN 'PURPOSE' THEN NULLIF(regexp_replace(purpose,
                                '^' || :whitespace || '+|' || :whitespace || '+$', '', 'g'), '')
                        END) COLLATE "C" AS group_key,
                       amount
                FROM bookings
            """ + REPORTING_FILTER + ")\n";

    private static final String SELECT_AGGREGATES = REPORTING_GROUP_INPUT + """
            , groups AS (
                SELECT group_key, COUNT(*) AS group_count,
                       COALESCE(SUM(amount) FILTER (WHERE amount > 0), 0) AS income,
                       COALESCE(SUM(amount) FILTER (WHERE amount < 0), 0) AS expenses,
                       SUM(amount) AS net
                FROM selected
                GROUP BY group_key
            ), totals AS (
                SELECT COUNT(*) AS total_groups, COALESCE(SUM(group_count), 0) AS total_count,
                       COALESCE(SUM(income), 0) AS total_income, COALESCE(SUM(expenses), 0) AS total_expenses,
                       COALESCE(SUM(net), 0) AS total_net
                FROM groups
            )
            SELECT page_groups.*, totals.*
            FROM totals
            LEFT JOIN (
                SELECT * FROM groups
                ORDER BY expenses ASC, group_key ASC NULLS LAST
                LIMIT :size OFFSET :offset
            ) AS page_groups ON TRUE
            ORDER BY page_groups.expenses ASC, page_groups.group_key ASC NULLS LAST
            """;

    private static final String SELECT_AGGREGATE_INPUT = REPORTING_GROUP_INPUT + """
            SELECT group_key, amount FROM selected
            ORDER BY group_key ASC NULLS LAST
            """;

    private static final String NUMERIC_OUT_OF_RANGE = "22003";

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
        var parameters = pageParameters(query.accountIban(), query.from(), query.to(), query.page(), query.size())
                .addValue("userId", query.userId());
        var items = jdbc.sql(SELECT_PAGE).paramSource(parameters).query(PostgresTransactionRepository::mapTransaction)
                .list();
        long total = jdbc.sql(COUNT_MATCHES).paramSource(parameters).query(Long.class).single();
        return new TransactionPage(items, query.page(), query.size(), total);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TransactionPage findForReport(ReportingQuery query, BookingListOptions options) {
        var parameters = reportingParameters(query).addValue("flow", options.flow().name());
        String field = switch (options.sortBy()) {
            case DATE -> "booking_date";
            case AMOUNT -> "amount";
            case COUNTERPARTY -> "lower(coalesce(nullif(counterparty_name, ''), nullif(merchant_normalized, ''))) COLLATE \"C\"";
            case PURPOSE -> "lower(nullif(purpose, '')) COLLATE \"C\"";
            case CATEGORY -> "lower(category) COLLATE \"C\"";
            case USER -> "lower(user_id) COLLATE \"C\"";
            case ACCOUNT -> "account_iban COLLATE \"C\"";
        };
        String ordering = " ORDER BY " + field + " " + options.order().name() + """
                 NULLS LAST, user_id COLLATE "C", account_iban COLLATE "C", transaction_id COLLATE "C"
                LIMIT :size OFFSET :offset
                """;
        var items = jdbc.sql(SELECT_REPORTING_PAGE + ordering).paramSource(parameters)
                .query(PostgresTransactionRepository::mapTransaction).list();
        long total = jdbc.sql(COUNT_REPORTING_MATCHES).paramSource(parameters).query(Long.class).single();
        return new TransactionPage(items, query.page(), query.size(), total);
    }

    /**
     * {@inheritDoc}
     *
     * <p>If a PostgreSQL sum exceeds its numeric range, one statement reads the same selection and
     * grouping keys for exact aggregation with Java decimals.
     */
    @Override
    public TransactionAggregatePage aggregateForReport(ReportingQuery query, TransactionGrouping grouping) {
        var parameters = reportingParameters(query).addValue("groupBy", grouping.name());
        try {
            return jdbc.sql(SELECT_AGGREGATES).paramSource(parameters).query(rows -> {
                return mapAggregates(rows, query);
            });
        } catch (DataAccessException failure) {
            if (!(failure.getMostSpecificCause() instanceof SQLException sql)
                    || !NUMERIC_OUT_OF_RANGE.equals(sql.getSQLState())) {
                throw failure;
            }
        }
        return jdbc.sql(SELECT_AGGREGATE_INPUT).paramSource(parameters)
                .query(rows -> {
                    return aggregateExactAmounts(rows, query);
                });
    }

    /**
     * Binds the account, dates, and pagination used by scoped reads and reports.
     *
     * @param accountIban the exact account filter, or null for all accounts
     * @param from the inclusive first booking day, or null for an open start
     * @param to the inclusive last booking day, or null for an open end
     * @param page the zero-based page index
     * @param size the maximum page size
     * @return the parameters in their JDBC representations
     */
    private static MapSqlParameterSource pageParameters(String accountIban, LocalDate from, LocalDate to,
                                                        int page, int size) {
        return new MapSqlParameterSource()
                .addValue("accountIban", accountIban, Types.VARCHAR)
                .addValue("fromEpochDay", toEpochDay(from), Types.INTEGER)
                .addValue("toEpochDay", toEpochDay(to), Types.INTEGER)
                .addValue("size", size)
                .addValue("offset", (long) page * size);
    }

    /**
     * Binds the shared filters and pagination for a reporting statement.
     *
     * @param query the requested filters and page
     * @return the parameters for the reporting statement
     */
    private static MapSqlParameterSource reportingParameters(ReportingQuery query) {
        return pageParameters(query.accountIban(), query.from(), query.to(), query.page(), query.size())
                .addValue("search", query.search(), Types.VARCHAR)
                .addValue("allowTypos", query.allowTypos())
                .addValue("uncategorizedOnly", query.uncategorizedOnly())
                .addValue("whitespace", WHITESPACE);
    }

    /**
     * Reads the groups in page order and the full totals supplied even if the group page is empty.
     *
     * @param rows the aggregate query result before its first row
     * @param query the requested group page
     * @return the grouped report for a single database snapshot
     * @throws SQLException if an aggregate column cannot be read
     * @throws IllegalStateException if the aggregate query did not produce the expected totals row
     */
    private static TransactionAggregatePage mapAggregates(ResultSet rows, ReportingQuery query) throws SQLException {
        if (!rows.next()) {
            throw new IllegalStateException("Reporting aggregate query returned no totals.");
        }
        long totalGroups = rows.getLong("total_groups");
        var totals = new TransactionAggregatePage.Totals(rows.getLong("total_count"), rows.getBigDecimal("total_income"),
                rows.getBigDecimal("total_expenses"), rows.getBigDecimal("total_net"));
        var groups = new ArrayList<TransactionAggregatePage.Group>();
        do {
            long count = rows.getLong("group_count");
            if (count > 0) {
                var amounts = new TransactionAggregatePage.Totals(count, rows.getBigDecimal("income"),
                        rows.getBigDecimal("expenses"), rows.getBigDecimal("net"));
                groups.add(new TransactionAggregatePage.Group(rows.getString("group_key"), amounts));
            }
        } while (rows.next());
        return new TransactionAggregatePage(groups, query.page(), query.size(), totalGroups, totals);
    }

    /**
     * Sums a filtered selection exactly when PostgreSQL cannot represent its aggregate amounts.
     *
     * @param rows the grouping keys and individual amounts in binary key order with nulls last
     * @param query the requested group page
     * @return the ordered group page and unpaged totals from the same statement snapshot
     * @throws SQLException if an input column cannot be read
     */
    private static TransactionAggregatePage aggregateExactAmounts(ResultSet rows, ReportingQuery query) throws SQLException {
        var groups = new LinkedHashMap<String, ExactTotals>();
        var totals = new ExactTotals();
        while (rows.next()) {
            String key = rows.getString("group_key");
            BigDecimal amount = rows.getBigDecimal("amount");
            groups.computeIfAbsent(key, ignored -> new ExactTotals()).add(amount);
            totals.add(amount);
        }
        // The ordered map keeps PostgreSQL's binary key order for ties in the stable stream sort.
        var page = groups.entrySet().stream()
                .sorted(Comparator.comparing(group -> group.getValue().expenses))
                .skip((long) query.page() * query.size()).limit(query.size())
                .map(group -> new TransactionAggregatePage.Group(group.getKey(), group.getValue().toTotals()))
                .toList();
        return new TransactionAggregatePage(page, query.page(), query.size(), groups.size(), totals.toTotals());
    }

    /** Accumulates exact EUR amounts and transaction counts for one report selection. */
    private static final class ExactTotals {
        private long count;
        private BigDecimal income = BigDecimal.ZERO;
        private BigDecimal expenses = BigDecimal.ZERO;
        private BigDecimal net = BigDecimal.ZERO;

        /**
         * Adds a transaction to the exact count and sums, retaining signed expenses.
         *
         * @param amount the exact signed amount of the transaction
         */
        private void add(BigDecimal amount) {
            count++;
            if (amount.signum() > 0) {
                income = income.add(amount);
            } else if (amount.signum() < 0) {
                expenses = expenses.add(amount);
            }
            net = net.add(amount);
        }

        /**
         * Returns the current totals as an immutable result.
         *
         * @return the transaction count and exact sums
         */
        private TransactionAggregatePage.Totals toTotals() {
            return new TransactionAggregatePage.Totals(count, income, expenses, net);
        }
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
