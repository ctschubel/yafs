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
import com.yafs.persistence.model.BookingListOptions;
import com.yafs.persistence.model.BookingListOptions.Field;
import com.yafs.persistence.model.BookingListOptions.Flow;
import com.yafs.persistence.model.BookingListOptions.Order;
import com.yafs.persistence.model.ReportingQuery;
import com.yafs.persistence.model.Transaction;
import com.yafs.persistence.model.TransactionGrouping;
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
            assertThat(jdbc.sql("""
                    SELECT version FROM flyway_schema_history
                    WHERE success AND version IS NOT NULL ORDER BY installed_rank
                    """).query(String.class).list()).containsExactly("1", "2");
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
     * Checks cross-user pagination, exact signed aggregates, and real purpose values alongside a missing group.
     */
    @Test
    void reportsAllUsersAndRetainsTotalsOutsideTheRequestedGroupPage() {
        Transaction income = reportTransaction("anna", ACCOUNT, HASH, DATE, "100.00000010",
                "Lohn", "lohn", "Mai", "income");
        Transaction firstDebit = reportTransaction("anna", ACCOUNT, "b".repeat(64), DATE, "-27.00000001",
                "Markt", "markt", " \tRechnung 41\u00A0", "groceries");
        Transaction secondDebit = reportTransaction("ben", ACCOUNT, "b".repeat(64), DATE, "-27.00000001",
                "Markt", "markt", "Rechnung 42", "groceries");
        Transaction zero = reportTransaction("ben", ACCOUNT, "c".repeat(64), DATE, "0.00",
                null, "", "Ohne Verwendungszweck", "uncategorized");
        Transaction otherAccount = reportTransaction("ben", OTHER_ACCOUNT, HASH, DATE.plusDays(1), "10.00",
                null, "", "\t\u00A0 ", "income");
        Transaction missingPurpose = reportTransaction("ben", ACCOUNT, "d".repeat(64), DATE, "0.00",
                null, "", null, "uncategorized");

        try (ConfigurableApplicationContext application = startService()) {
            TransactionRepository repository = application.getBean(TransactionRepository.class);
            for (Transaction transaction : List.of(zero, income, secondDebit, otherAccount, firstDebit, missingPurpose)) {
                assertThat(repository.insertIfAbsent(transaction)).isTrue();
            }

            var all = new ReportingQuery(null, null, null, null, true, false, 0, 10);
            assertThat(repository.findForReport(all, BookingListOptions.DEFAULT).items())
                    .containsExactly(otherAccount, income, firstDebit, secondDebit, zero, missingPurpose);
            var accountAndDay = new ReportingQuery(ACCOUNT, DATE, DATE, null, true, false, 2, 1);
            assertThat(repository.findForReport(accountAndDay, BookingListOptions.DEFAULT))
                    .isEqualTo(new TransactionPage(List.of(secondDebit), 2, 1, 5));

            var secondPage = new ReportingQuery(null, null, null, null, true, false, 1, 1);
            assertThat(repository.findForReport(secondPage, new BookingListOptions(Flow.EXPENSES, Field.AMOUNT, Order.DESC)))
                    .isEqualTo(new TransactionPage(List.of(secondDebit), 1, 1, 2));
            assertThat(repository.findForReport(all, new BookingListOptions(Flow.INCOME, Field.AMOUNT, Order.ASC)).items())
                    .containsExactly(otherAccount, income);
            assertThat(repository.findForReport(all, new BookingListOptions(Flow.INCOME, Field.AMOUNT, Order.DESC)).items())
                    .containsExactly(income, otherAccount);
            for (Field field : List.of(Field.COUNTERPARTY, Field.PURPOSE, Field.CATEGORY, Field.USER, Field.ACCOUNT)) {
                assertThat(repository.findForReport(all, new BookingListOptions(Flow.ALL, field, Order.ASC)).items())
                        .containsExactlyInAnyOrder(income, firstDebit, secondDebit, zero, otherAccount, missingPurpose);
            }
            assertThat(repository.findForReport(all, new BookingListOptions(Flow.ALL, Field.COUNTERPARTY, Order.ASC)).items())
                    .startsWith(income, firstDebit, secondDebit);
            assertThat(repository.findForReport(all, new BookingListOptions(Flow.ALL, Field.PURPOSE, Order.DESC)).items())
                    .endsWith(missingPurpose);

            var firstGroupPage = new ReportingQuery(null, null, null, null, true, false, 0, 1);
            var category = repository.aggregateForReport(firstGroupPage, TransactionGrouping.CATEGORY);
            assertThat(category.items()).singleElement().satisfies(group -> {
                assertThat(group.key()).isEqualTo("groceries");
                assertThat(group.totals().count()).isEqualTo(2);
                assertThat(group.totals().expenses()).isEqualByComparingTo("-54.00000002");
            });
            assertThat(category.totalGroups()).isEqualTo(3);
            assertThat(category.totals().count()).isEqualTo(6);
            assertThat(category.totals().income()).isEqualByComparingTo("110.00000010");
            assertThat(category.totals().expenses()).isEqualByComparingTo("-54.00000002");
            assertThat(category.totals().net()).isEqualByComparingTo("56.00000008");

            var beyondEnd = new ReportingQuery(null, null, null, null, true, false, 3, 1);
            var emptyGroupPage = repository.aggregateForReport(beyondEnd, TransactionGrouping.CATEGORY);
            assertThat(emptyGroupPage.items()).isEmpty();
            assertThat(emptyGroupPage.totalGroups()).isEqualTo(category.totalGroups());
            assertThat(emptyGroupPage.totals()).isEqualTo(category.totals());

            var purpose = repository.aggregateForReport(all, TransactionGrouping.PURPOSE);
            assertThat(purpose.items()).extracting(group -> group.key())
                    .containsExactly("Rechnung 41", "Rechnung 42", "Mai", "Ohne Verwendungszweck", null);
            assertThat(purpose.items().get(4).totals().count()).isEqualTo(2);
            var counterparties = repository.aggregateForReport(all, TransactionGrouping.COUNTERPARTY);
            assertThat(counterparties.items()).extracting(group -> group.key()).containsExactly("markt", "lohn", null);
            assertThat(counterparties.items().get(0).totals().count()).isEqualTo(2);
            assertThat(counterparties.items().get(2).totals().count()).isEqualTo(3);

            var noMatches = new ReportingQuery(null, DATE.plusDays(2), null, null, true, false, 0, 1);
            var empty = repository.aggregateForReport(noMatches, TransactionGrouping.PURPOSE);
            assertThat(empty.items()).isEmpty();
            assertThat(empty.totalGroups()).isZero();
            assertThat(empty.totals().count()).isZero();
            assertThat(empty.totals().income()).isZero();
            assertThat(empty.totals().expenses()).isZero();
            assertThat(empty.totals().net()).isZero();
        }
    }

    /**
     * Checks exact grouped and unpaged sums when individually valid amounts exceed PostgreSQL's sum range.
     */
    @Test
    void reportsExactAmountsBeyondPostgresSumRange() {
        BigDecimal large = new BigDecimal("9" + "0".repeat(131_071));
        String credit = large.toPlainString();
        String debit = large.negate().toPlainString();
        String debitWithFraction = large.negate().subtract(new BigDecimal("0.001")).toPlainString();
        BigDecimal doubled = large.add(large);
        String supplementaryKey = "\uD83D\uDE00";
        String basicPlaneKey = "\uE000";
        var fixtures = List.of(
                reportTransaction("a", ACCOUNT, HASH, DATE, debit, "Makrt", "", "Miete", "uncategorized"),
                reportTransaction("b", ACCOUNT, HASH, DATE, debitWithFraction, "Makrt", "", " Miete\t", "uncategorized"),
                reportTransaction("c", ACCOUNT, HASH, DATE, credit, "Lohn Makrt", "", supplementaryKey, "uncategorized"),
                reportTransaction("d", ACCOUNT, HASH, DATE, credit, "Lohn Makrt", "", basicPlaneKey, "uncategorized"),
                reportTransaction("e", ACCOUNT, HASH, DATE, "-1.001", "Makrt", "", null, "uncategorized"),
                reportTransaction("f", ACCOUNT, HASH, DATE, "-1.001", "Makrt", "", "Ohne Verwendungszweck", "uncategorized"),
                reportTransaction("g", ACCOUNT, HASH, DATE, "0.000", "Makrt", "", " ", "uncategorized"),
                reportTransaction("h", OTHER_ACCOUNT, HASH, DATE, credit, "Makrt", "", null, "uncategorized"),
                reportTransaction("i", ACCOUNT, HASH, DATE.plusDays(1), credit, "Makrt", "", null, "uncategorized"),
                reportTransaction("j", ACCOUNT, HASH, DATE, credit, "Makrt", "", null, "groceries"),
                reportTransaction("k", ACCOUNT, HASH, DATE, credit, "Anderer Händler", "", null, "uncategorized"));

        try (ConfigurableApplicationContext application = startService()) {
            TransactionRepository repository = application.getBean(TransactionRepository.class);
            for (Transaction transaction : fixtures) {
                assertThat(repository.insertIfAbsent(transaction)).isTrue();
            }

            var all = new ReportingQuery(ACCOUNT, DATE, DATE, "markt", true, true, 0, 10);
            var report = repository.aggregateForReport(all, TransactionGrouping.PURPOSE);
            assertThat(report.items()).extracting(group -> group.key())
                    .containsExactly("Miete", "Ohne Verwendungszweck", null, basicPlaneKey, supplementaryKey);
            assertThat(report.items().get(0).totals().expenses())
                    .isEqualByComparingTo(doubled.negate().subtract(new BigDecimal("0.001")));
            assertThat(report.items().get(2).totals().count()).isEqualTo(2);
            assertThat(report.totalGroups()).isEqualTo(5);
            assertThat(report.totals().count()).isEqualTo(7);
            assertThat(report.totals().income()).isEqualByComparingTo(doubled);
            assertThat(report.totals().expenses())
                    .isEqualByComparingTo(doubled.negate().subtract(new BigDecimal("2.003")));
            assertThat(report.totals().net()).isEqualByComparingTo("-2.003");

            var page = new ReportingQuery(ACCOUNT, DATE, DATE, "markt", true, true, 1, 2);
            var paged = repository.aggregateForReport(page, TransactionGrouping.PURPOSE);
            assertThat(paged.items()).containsExactlyElementsOf(report.items().subList(2, 4));
            assertThat(paged.totals()).isEqualTo(report.totals());
            assertThat(paged.totalGroups()).isEqualTo(5);

            var beyondEnd = new ReportingQuery(ACCOUNT, DATE, DATE, "markt", true, true, 3, 2);
            var empty = repository.aggregateForReport(beyondEnd, TransactionGrouping.PURPOSE);
            assertThat(empty.items()).isEmpty();
            assertThat(empty.totals()).isEqualTo(report.totals());
            assertThat(empty.totalGroups()).isEqualTo(5);

            var totalOverflowOnly = new ReportingQuery(ACCOUNT, DATE, DATE, "lohn markt", true, true, 0, 10);
            var credits = repository.aggregateForReport(totalOverflowOnly, TransactionGrouping.PURPOSE);
            assertThat(credits.items()).extracting(group -> group.key()).containsExactly(basicPlaneKey, supplementaryKey);
            assertThat(credits.totals().count()).isEqualTo(2);
            assertThat(credits.totals().income()).isEqualByComparingTo(doubled);
            assertThat(credits.totals().net()).isEqualByComparingTo(doubled);
        }
    }

    /**
     * Checks literal search terms, all edit types, and filters shared by the list and the aggregate.
     */
    @Test
    void appliesTheSameExactAndFuzzySearchToListAndAggregate() {
        Transaction exact = reportTransaction("a", ACCOUNT, HASH, DATE, "-1.00",
                "WOCHENMARKT West", "GEMÜSE", "Beleg", "groceries");
        Transaction deletion = reportTransaction("b", ACCOUNT, HASH, DATE, "-2.00",
                "Wochnmarkt West", "", "Gemüse 50%_Rabatt", "uncategorized");
        Transaction insertion = reportTransaction("c", ACCOUNT, HASH, DATE, "-3.00",
                null, "Wochenmmarkt", "gemüse", "uncategorized");
        Transaction replacement = reportTransaction("d", ACCOUNT, HASH, DATE, "-4.00",
                null, "gemüse", "WochemMarkt", "uncategorized");
        Transaction transposition = reportTransaction("e", ACCOUNT, HASH, DATE, "-5.00",
                null, "gemüse", "Wochemnarkt", "uncategorized");
        Transaction partial = reportTransaction("f", ACCOUNT, HASH, DATE, "-6.00",
                "WochnmarktWest", "gemüse", null, "uncategorized");
        Transaction wrongAccount = reportTransaction("g", OTHER_ACCOUNT, HASH, DATE, "-7.00",
                "Wochnmarkt", "gemüse", null, "uncategorized");
        Transaction laterDate = reportTransaction("h", ACCOUNT, HASH, DATE.plusDays(1), "-8.00",
                "Wochnmarkt", "", "gemüse", "uncategorized");
        Transaction numeric = reportTransaction("i", ACCOUNT, HASH, DATE, "-9.00",
                "aBd 12435", "gemüse", null, "uncategorized");

        try (ConfigurableApplicationContext application = startService()) {
            TransactionRepository repository = application.getBean(TransactionRepository.class);
            for (Transaction transaction : List.of(exact, deletion, insertion, replacement, transposition, partial,
                    wrongAccount, laterDate, numeric)) {
                assertThat(repository.insertIfAbsent(transaction)).isTrue();
            }

            var fuzzy = new ReportingQuery(ACCOUNT, DATE, DATE, "  wochenmarkt\u00A0GEMÜSE\t", true, true, 0, 2);
            assertThat(repository.findForReport(fuzzy, BookingListOptions.DEFAULT)).isEqualTo(
                    new TransactionPage(List.of(deletion, insertion), 0, 2, 4));
            var fuzzyNextPage = new ReportingQuery(ACCOUNT, DATE, DATE, "wochenmarkt gemüse", true, true, 1, 2);
            assertThat(repository.findForReport(fuzzyNextPage, BookingListOptions.DEFAULT).items()).containsExactly(replacement, transposition);
            var aggregates = repository.aggregateForReport(fuzzy, TransactionGrouping.CATEGORY);
            assertThat(aggregates.totalGroups()).isEqualTo(1);
            assertThat(aggregates.totals().count()).isEqualTo(4);
            assertThat(aggregates.totals().expenses()).isEqualByComparingTo("-14.00");

            var strict = new ReportingQuery(ACCOUNT, DATE, DATE, "wochenmarkt gemüse", false, false, 0, 10);
            assertThat(repository.findForReport(strict, BookingListOptions.DEFAULT).items()).containsExactly(exact);
            var punctuation = new ReportingQuery(null, null, null, "%_", true, false, 0, 10);
            assertThat(repository.findForReport(punctuation, BookingListOptions.DEFAULT).items()).containsExactly(deletion);
            var shortWord = new ReportingQuery(null, null, null, "abc", true, false, 0, 10);
            assertThat(repository.findForReport(shortWord, BookingListOptions.DEFAULT).items()).isEmpty();
            var digits = new ReportingQuery(null, null, null, "12345", true, false, 0, 10);
            assertThat(repository.findForReport(digits, BookingListOptions.DEFAULT).items()).containsExactly(numeric);
            var blank = new ReportingQuery(ACCOUNT, DATE, DATE, " \t", true, true, 0, 10);
            assertThat(repository.findForReport(blank, BookingListOptions.DEFAULT).items())
                    .containsExactly(deletion, insertion, replacement, transposition, partial, numeric);
        }
    }

    /**
     * Creates a synthetic transaction with the fields used by the reporting queries.
     *
     * @param user the synthetic owner
     * @param account the own account IBAN
     * @param hash the row hash in the transaction key
     * @param date the booking date for filtering and sorting
     * @param amount the exact signed EUR amount
     * @param originalName the original counterparty, or null if absent
     * @param merchant the normalized counterparty, or the empty string if absent
     * @param purpose the stored purpose, or null if absent
     * @param category the stored category ID
     * @return the transaction to store in the test database
     */
    private static Transaction reportTransaction(String user, String account, String hash, LocalDate date, String amount,
                                                 String originalName, String merchant, String purpose, String category) {
        return new Transaction(new TransactionKey(user, account, hash), date, new BigDecimal(amount), "EUR",
                originalName, purpose, merchant, category, false, null, null, STORED_AT);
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
