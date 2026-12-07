package com.yafs.persistence.repository.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.yafs.persistence.PersistenceApplication;
import com.yafs.persistence.model.Transaction;
import com.yafs.persistence.model.TransactionKey;
import com.yafs.persistence.model.TransactionPage;
import com.yafs.persistence.model.TransactionQuery;
import com.yafs.persistence.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Verifies the transaction store against PostgreSQL using the production migrations and application configuration.
 */
@Testcontainers
class PostgresTransactionRepositoryTest {

    private static final String ACCOUNT = "DE02120300000000202051";
    private static final String OTHER_ACCOUNT = "DE89370400440532013000";
    private static final String HASH = "a".repeat(64);
    private static final LocalDate DATE = LocalDate.of(2026, 12, 4);
    private static final Instant STORED_AT = Instant.parse("2026-12-06T15:22:05.123456Z");

    @Container
    private final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    /**
     * Starts with an empty database and verifies committed, immutable first writes across a service restart.
     *
     * @throws Exception if a competing insert cannot complete
     */
    @Test
    void migratesAndPreservesCommittedTransactionsAcrossRestart() throws Exception {
        TransactionKey key = new TransactionKey("user-a", ACCOUNT, HASH);
        Transaction original = new Transaction(key, DATE, new BigDecimal("-12345678901234567890.123456789012345"),
                "EUR", "Bäckerei", "Beleg über Kaffee", "baeckerei", "food", true,
                "f".repeat(64), "bakery-rule", STORED_AT);
        Transaction duplicate = new Transaction(key, DATE.plusDays(2), new BigDecimal("900.01"), "EUR",
                "Other counterparty", "Other purpose", "other", "travel", false, null, null,
                STORED_AT.plusSeconds(5));

        try (ConfigurableApplicationContext application = startService()) {
            TransactionRepository repository = application.getBean(TransactionRepository.class);
            assertThat(repository.insertIfAbsent(original)).isTrue();
            assertThat(repository.insertIfAbsent(duplicate)).isFalse();
            assertThat(repository.insertIfAbsent(original)).isFalse();
            assertThat(repository.findById(key)).contains(original);

            Transaction otherAccount = newTransaction("user-a", OTHER_ACCOUNT, DATE);
            Transaction otherUser = newTransaction("user-b", ACCOUNT, DATE);
            assertThat(repository.insertIfAbsent(otherAccount)).isTrue();
            assertThat(repository.insertIfAbsent(otherUser)).isTrue();
            assertThat(repository.findById(otherUser.key())).contains(otherUser);

            TransactionQuery firstPageQuery = new TransactionQuery("user-a", null, DATE, DATE, 0, 1);
            TransactionPage firstPage = repository.findAll(firstPageQuery);
            assertThat(firstPage.totalElements()).isEqualTo(2);
            assertThat(firstPage.items()).containsExactly(original);

            TransactionPage secondPage = repository.findAll(new TransactionQuery("user-a", null,
                    null, null, 1, 1));
            assertThat(secondPage.items()).containsExactly(otherAccount);
            assertThat(repository.findAll(new TransactionQuery("user-a", OTHER_ACCOUNT,
                    null, null, 0, 10)).items()).containsExactly(otherAccount);
            assertThat(repository.findAll(new TransactionQuery("user-a", null,
                    DATE.plusDays(1), null, 0, 10)).items()).isEmpty();

            Transaction concurrentOriginal = newTransaction("user-c", ACCOUNT, DATE);
            Transaction concurrentDuplicate = newTransaction("user-c", ACCOUNT, DATE.minusDays(1));
            Transaction winner = insertConcurrently(repository, concurrentOriginal, concurrentDuplicate);
            assertThat(repository.findById(winner.key())).contains(winner);
        }

        try (ConfigurableApplicationContext restarted = startService()) {
            TransactionRepository repository = restarted.getBean(TransactionRepository.class);
            assertThat(repository.findById(key)).contains(original);
            assertThat(repository.insertIfAbsent(original)).isFalse();
            assertThat(repository.findById(key)).contains(original);
            JdbcClient jdbc = restarted.getBean(JdbcClient.class);
            assertThat(jdbc.sql("SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL")
                    .query(String.class).list()).containsExactly("1");
        }
    }

    /**
     * Checks user isolation, inclusive date filters, stable ordering, and the filtered total across pages.
     */
    @Test
    void filtersSortsAndPaginatesTransactions() {
        String userId = "list-user";
        Transaction newer = newTransaction(userId, OTHER_ACCOUNT, DATE.plusDays(1), "b".repeat(64));
        Transaction first = newTransaction(userId, ACCOUNT, DATE);
        Transaction second = newTransaction(userId, ACCOUNT, DATE, "b".repeat(64));
        Transaction otherAccount = newTransaction(userId, OTHER_ACCOUNT, DATE);
        Transaction older = newTransaction(userId, ACCOUNT, DATE.minusDays(1), "c".repeat(64));
        Transaction otherUser = newTransaction("other-user", ACCOUNT, DATE);

        try (ConfigurableApplicationContext application = startService()) {
            TransactionRepository repository = application.getBean(TransactionRepository.class);
            for (Transaction transaction : List.of(second, otherAccount, older, newer, otherUser, first)) {
                assertThat(repository.insertIfAbsent(transaction)).isTrue();
            }

            assertThat(repository.findAll(new TransactionQuery(userId, null, null, null, 0, 10)).items())
                    .containsExactly(newer, first, second, otherAccount, older);
            assertThat(repository.findAll(new TransactionQuery(userId, null, DATE, null, 0, 10)).items())
                    .containsExactly(newer, first, second, otherAccount);
            assertThat(repository.findAll(new TransactionQuery(userId, null, null, DATE, 0, 10)).items())
                    .containsExactly(first, second, otherAccount, older);

            assertThat(repository.findAll(new TransactionQuery(userId, ACCOUNT, DATE, DATE, 0, 1)))
                    .isEqualTo(new TransactionPage(List.of(first), 0, 1, 2));
            assertThat(repository.findAll(new TransactionQuery(userId, ACCOUNT, DATE, DATE, 1, 1)))
                    .isEqualTo(new TransactionPage(List.of(second), 1, 1, 2));
            assertThat(repository.findAll(new TransactionQuery(userId, ACCOUNT, DATE, DATE, 2, 1)))
                    .isEqualTo(new TransactionPage(List.of(), 2, 1, 2));
        }
    }

    /**
     * Verifies that long opaque identifiers remain distinct and that replays keep the first transaction.
     */
    @Test
    void storesDistinctLongUserIdsWithoutTruncation() {
        String firstUser = longUserId(2930);
        String secondUser = longUserId(1242);
        Transaction original = newTransaction(firstUser, ACCOUNT, DATE);
        Transaction otherUser = newTransaction(secondUser, ACCOUNT, DATE);
        Transaction replay = new Transaction(original.key(), DATE, BigDecimal.TEN, "EUR", null, null,
                "merchant", "travel", false, null, null, STORED_AT);
        try (ConfigurableApplicationContext application = startService()) {
            TransactionRepository repository = application.getBean(TransactionRepository.class);
            assertThat(repository.insertIfAbsent(original)).isTrue();
            assertThat(repository.insertIfAbsent(otherUser)).isTrue();
            assertThat(repository.insertIfAbsent(replay)).isFalse();
            assertThat(repository.findById(original.key())).contains(original);
            assertThat(repository.findById(otherUser.key())).contains(otherUser);
            assertThat(repository.findAll(new TransactionQuery(firstUser, null, null, null, 0, 10)).items())
                    .containsExactly(original);
        }
    }

    /**
     * Checks that JDBC preserves ISO dates at the first allowed year and during the Gregorian cutover.
     */
    @Test
    void roundTripsHistoricalBookingDates() {
        Transaction firstIsoYear = newTransaction("historical", ACCOUNT, LocalDate.of(0, 2, 29));
        Transaction gregorianCutover = newTransaction("historical", OTHER_ACCOUNT, LocalDate.of(1582, 10, 5));
        try (ConfigurableApplicationContext application = startService()) {
            TransactionRepository repository = application.getBean(TransactionRepository.class);
            assertThat(repository.insertIfAbsent(firstIsoYear)).isTrue();
            assertThat(repository.insertIfAbsent(gregorianCutover)).isTrue();
            assertThat(repository.findById(firstIsoYear.key())).contains(firstIsoYear);
            assertThat(repository.findById(gregorianCutover.key())).contains(gregorianCutover);
            assertThat(repository.findAll(new TransactionQuery("historical", null,
                    gregorianCutover.bookingDate(), gregorianCutover.bookingDate(), 0, 10)).items())
                    .containsExactly(gregorianCutover);
        }
    }

    /**
     * Generates a reproducible identifier whose index entry would exceed the B-tree limit.
     *
     * @param seed the seed determining the identifier contents
     * @return the opaque user identifier
     */
    private static String longUserId(long seed) {
        StringBuilder userId = new StringBuilder(5_000);
        new Random(seed).ints(5_000, '!', '~' + 1).forEach(userId::appendCodePoint);
        return userId.toString();
    }

    /**
     * Issues two inserts for the same key from separate threads to test the database conflict handling.
     *
     * @param repository the transaction store under test
     * @param original one candidate for storage
     * @param duplicate the other candidate with the same key
     * @return the transaction whose transaction inserted a row
     * @throws Exception if either insert fails or times out
     */
    private static Transaction insertConcurrently(TransactionRepository repository, Transaction original, Transaction duplicate)
            throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return repository.insertIfAbsent(original);
            });
            var second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return repository.insertIfAbsent(duplicate);
            });
            boolean firstInserted = first.get(10, TimeUnit.SECONDS);
            boolean secondInserted = second.get(10, TimeUnit.SECONDS);
            assertThat(firstInserted).isNotEqualTo(secondInserted);
            return firstInserted ? original : duplicate;
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * Creates a transaction with optional fields absent and a key that reuses the tested row hash.
     *
     * @param userId the owning user
     * @param accountIban the account being booked
     * @param bookingDate the date used for ordering and filtering
     * @return a transaction for the given user and account
     */
    private static Transaction newTransaction(String userId, String accountIban, LocalDate bookingDate) {
        return newTransaction(userId, accountIban, bookingDate, HASH);
    }

    /**
     * Creates a transaction with optional fields absent and a specific row hash.
     *
     * @param userId the owning user
     * @param accountIban the account being booked
     * @param bookingDate the date used for ordering and filtering
     * @param hash the row hash in the transaction key
     * @return a transaction with the requested key and date
     */
    private static Transaction newTransaction(String userId, String accountIban, LocalDate bookingDate, String hash) {
        return new Transaction(new TransactionKey(userId, accountIban, hash), bookingDate, BigDecimal.ZERO,
                "EUR", null, null, "", "uncategorized", false, null, null, STORED_AT);
    }

    /**
     * Starts the normal application against the test database, leaving the unrelated Kafka listener stopped.
     *
     * @return the running application context, which the caller must close
     */
    private ConfigurableApplicationContext startService() {
        return new SpringApplicationBuilder(PersistenceApplication.class).web(WebApplicationType.NONE).run(
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.kafka.listener.auto-startup=false");
    }
}
