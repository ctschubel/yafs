package com.yafs.persistence.appservices.rest;

import com.yafs.persistence.model.BookingListOptions;
import com.yafs.persistence.model.ReportingQuery;
import com.yafs.persistence.model.Transaction;
import com.yafs.persistence.model.TransactionAggregatePage;
import com.yafs.persistence.model.TransactionGrouping;
import com.yafs.persistence.model.TransactionKey;
import com.yafs.persistence.model.TransactionPage;
import com.yafs.persistence.model.TransactionQuery;
import com.yafs.persistence.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies the HTTP contract at the service's MVC boundary. */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "spring.kafka.listener.auto-startup=false"
})
@AutoConfigureMockMvc
class TransactionControllerTest {
    private static final String PATH = "/api/v1/transactions";
    private static final String REPORTING_LIST = "/api/v1/reporting/transactions";
    private static final String REPORTING_AGGREGATES = "/api/v1/reporting/transaction-aggregates";
    private static final String USER_HEADER = "X-User-Id";
    private static final String USER = "caseSensitiveUser";
    private static final String IBAN = "DE00000000000000000042";
    private static final String OTHER_IBAN = "DE00000000000000000043";
    private static final String HASH = "a".repeat(64);
    private static final String OTHER_HASH = "b".repeat(64);
    private static final LocalDate DATE = LocalDate.of(2026, 5, 15);
    private static final Instant STORED_AT = Instant.parse("2026-05-17T14:12:07.001542Z");

    @Autowired
    private MockMvc mvc;

    @MockBean
    private TransactionRepository repository;

    /**
     * Checks the full key, matching whitespace handling with import, and all fields of the transaction response.
     *
     * @throws Exception if the MVC request cannot be executed
     */
    @Test
    void readsTransactionByFullKeyAndPreservesWireValues() throws Exception {
        Transaction transaction = newTransaction(IBAN, HASH, DATE, "-123456789012345678.00000100");
        when(repository.findById(transaction.key())).thenReturn(Optional.of(transaction));

        mvc.perform(get(PATH + "/{transactionId}", HASH).header(USER_HEADER, " " + USER + "\t")
                        .queryParam("accountIban", IBAN))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.userId").value(USER))
                .andExpect(jsonPath("$.accountIban").value(IBAN))
                .andExpect(jsonPath("$.transactionId").value(HASH))
                .andExpect(jsonPath("$.bookingDate").value("2026-05-15"))
                .andExpect(jsonPath("$.amount").isString())
                .andExpect(jsonPath("$.amount").value("-123456789012345678.00000100"))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.counterpartyName").value(nullValue()))
                .andExpect(jsonPath("$.purpose").value("synthetic reference"))
                .andExpect(jsonPath("$.merchantNormalized").value(""))
                .andExpect(jsonPath("$.category").value("uncategorized"))
                .andExpect(jsonPath("$.isRecurring").value(true))
                .andExpect(jsonPath("$.classificationConfigVersion").value("example-version"))
                .andExpect(jsonPath("$.classificationRuleId").value(nullValue()))
                .andExpect(jsonPath("$.storedAt").value(STORED_AT.toString()));
    }

    /**
     * Selects the right account for identical row hashes and returns a problem for any mismatched user.
     *
     * @throws Exception if an MVC request cannot be executed
     */
    @Test
    void scopesLookupsByUserAndAccountEvenForIdenticalHashes() throws Exception {
        Transaction first = newTransaction(IBAN, HASH, DATE, "1E+1");
        Transaction second = newTransaction(OTHER_IBAN, HASH, DATE, "20.00");
        when(repository.findById(first.key())).thenReturn(Optional.of(first));
        when(repository.findById(second.key())).thenReturn(Optional.of(second));

        mvc.perform(get(PATH + "/{transactionId}", HASH).header(USER_HEADER, USER).queryParam("accountIban", IBAN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value("10"));
        mvc.perform(get(PATH + "/{transactionId}", HASH).header(USER_HEADER, USER).queryParam("accountIban", OTHER_IBAN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value("20.00"));
        problem(mvc.perform(get(PATH + "/{transactionId}", HASH).header(USER_HEADER, "CaseSensitiveUser")
                .queryParam("accountIban", IBAN)), 404);
    }

    /**
     * Returns the repository's item order and totals while applying default pagination.
     *
     * @throws Exception if the MVC request cannot be executed
     */
    @Test
    void returnsOrderedItemsFromAllAccountsWithDefaultPagination() throws Exception {
        Transaction newest = newTransaction(OTHER_IBAN, HASH, DATE.plusDays(1), "5.00");
        Transaction firstTie = newTransaction(IBAN, HASH, DATE, "3.00");
        Transaction secondTie = newTransaction(IBAN, OTHER_HASH, DATE, "2.00");
        Transaction lastTie = newTransaction(OTHER_IBAN, HASH, DATE, "1.00");
        TransactionQuery query = new TransactionQuery(USER, null, null, null, 0, 50);
        when(repository.findAll(query)).thenReturn(new TransactionPage(List.of(newest, firstTie, secondTie, lastTie), 0, 50, 4));

        mvc.perform(get(PATH).header(USER_HEADER, USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].amount", contains("5.00", "3.00", "2.00", "1.00")))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.totalElements").value(4));
    }

    /**
     * Passes the exact account and both date boundaries and retains the total for an empty page.
     *
     * @throws Exception if the MVC request cannot be executed
     */
    @Test
    void appliesAllFiltersAndPreservesTotalOnAnEmptyPage() throws Exception {
        TransactionQuery query = new TransactionQuery(USER, IBAN, DATE, DATE, 50, 100);
        when(repository.findAll(query)).thenReturn(new TransactionPage(List.of(), 50, 100, 1));

        mvc.perform(get(PATH).header(USER_HEADER, USER).queryParam("accountIban", IBAN)
                        .queryParam("from", DATE.toString()).queryParam("to", DATE.toString())
                        .queryParam("page", "50").queryParam("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(50))
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    /**
     * Accepts an omitted end boundary and the highest representable row offset.
     *
     * @throws Exception if the MVC request cannot be executed
     */
    @Test
    void acceptsAnOpenDateFilterAndTheLargestOffset() throws Exception {
        TransactionQuery query = new TransactionQuery(USER, null, DATE, null, Integer.MAX_VALUE, 1);
        when(repository.findAll(query)).thenReturn(new TransactionPage(List.of(), Integer.MAX_VALUE, 1, 0));

        mvc.perform(get(PATH).header(USER_HEADER, USER).queryParam("from", DATE.toString())
                        .queryParam("page", String.valueOf(Integer.MAX_VALUE)).queryParam("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(Integer.MAX_VALUE))
                .andExpect(jsonPath("$.size").value(1));
    }

    /**
     * Rejects each supplied invalid filter or pagination parameter before querying the repository.
     *
     * @param parameter the query parameter name
     * @param value the invalid query value, or the empty string
     * @throws Exception if the MVC request cannot be executed
     */
    @ParameterizedTest
    @CsvSource({"accountIban,''", "accountIban,DE0000000000000000004X", "from,''", "from,2026-02-29",
            "from,2026-5-15", "from,+10000-01-01", "to,''", "to,2026-15-05", "page,''", "page,-1",
            "page,2147483648", "page,2147483647", "size,''", "size,0", "size,101", "size,1.5"})
    void rejectsMalformedFiltersAndPagination(String parameter, String value) throws Exception {
        problem(mvc.perform(get(PATH).header(USER_HEADER, USER).queryParam(parameter, value)), 400);
        verifyNoInteractions(repository);
    }

    /**
     * Rejects a reversed date range even when both individual values are valid transaction days.
     *
     * @throws Exception if the MVC request cannot be executed
     */
    @Test
    void rejectsAReversedDateRange() throws Exception {
        problem(mvc.perform(get(PATH).header(USER_HEADER, USER)
                .queryParam("from", "2026-06-01").queryParam("to", "2026-05-31")), 400);
        verifyNoInteractions(repository);
    }

    /**
     * Rejects missing or blank required values and malformed individual transaction keys.
     *
     * @throws Exception if an MVC request cannot be executed
     */
    @Test
    void rejectsMissingOrInvalidRequiredValues() throws Exception {
        problem(mvc.perform(get(PATH)), 400);
        problem(mvc.perform(get(PATH).header(USER_HEADER, "   ")), 400);
        problem(mvc.perform(get(PATH + "/{transactionId}", HASH).queryParam("accountIban", IBAN)), 400);
        problem(mvc.perform(get(PATH + "/{transactionId}", HASH).header(USER_HEADER, USER)), 400);
        problem(mvc.perform(get(PATH + "/{transactionId}", HASH).header(USER_HEADER, USER)
                .queryParam("accountIban", "")), 400);
        problem(mvc.perform(get(PATH + "/{transactionId}", "A".repeat(64)).header(USER_HEADER, USER)
                .queryParam("accountIban", IBAN)), 400);
        verifyNoInteractions(repository);
    }

    /**
     * Reads the default reporting page without a user header and applies all optional filters when supplied.
     *
     * @throws Exception if an MVC request cannot be executed
     */
    @Test
    void reportsTransactionsWithoutUserContext() throws Exception {
        var defaults = new ReportingQuery(null, null, null, null, true, false, 0, 50);
        var first = newTransaction(IBAN, HASH, DATE, "-1.00");
        when(repository.findForReport(defaults, BookingListOptions.DEFAULT)).thenReturn(new TransactionPage(List.of(first), 0, 50, 1));
        mvc.perform(get(REPORTING_LIST))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].userId").value(USER))
                .andExpect(jsonPath("$.items[0].accountIban").value(IBAN))
                .andExpect(jsonPath("$.items[0].transactionId").value(HASH))
                .andExpect(jsonPath("$.totalElements").value(1));

        var filters = new ReportingQuery(IBAN, DATE, DATE, "Beleg %_", false, true, 3, 5);
        var options = new BookingListOptions(BookingListOptions.Flow.EXPENSES, BookingListOptions.Field.AMOUNT,
                BookingListOptions.Order.ASC);
        when(repository.findForReport(filters, options)).thenReturn(new TransactionPage(List.of(), 3, 5, 1));
        mvc.perform(get(REPORTING_LIST).queryParam("accountIban", IBAN)
                        .queryParam("from", DATE.toString()).queryParam("to", DATE.toString())
                        .queryParam("flow", "expenses").queryParam("sortBy", "amount").queryParam("order", "asc")
                        .queryParam("q", "Beleg %_").queryParam("allowTypos", "false")
                        .queryParam("uncategorizedOnly", "true").queryParam("page", "3").queryParam("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(3))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    /**
     * Verifies that unknown and blank list controls yield a validation problem.
     *
     * @throws Exception if the MVC request cannot be executed
     */
    @Test
    void rejectsInvalidBookingListOptions() throws Exception {
        for (String parameter : List.of("flow", "sortBy", "order")) {
            for (String invalid : List.of("", "other")) {
                mvc.perform(get(REPORTING_LIST).queryParam(parameter, invalid))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.detail").value("Invalid " + parameter + " value."));
            }
        }
    }

    /**
     * Serializes exact signed aggregates with a nullable key, numeric counts, and unpaged totals.
     *
     * @throws Exception if the MVC request cannot be executed
     */
    @Test
    void reportsExactSignedAggregatesWithoutUserContext() throws Exception {
        var filters = new ReportingQuery(IBAN, DATE, DATE, "Beleg", true, false, 1, 1);
        var groupTotals = new TransactionAggregatePage.Totals(2, BigDecimal.TEN, new BigDecimal("-0.0000000123"),
                new BigDecimal("9.9999999877"));
        var totals = new TransactionAggregatePage.Totals(3, BigDecimal.TEN, new BigDecimal("-1.0000000123"),
                new BigDecimal("8.9999999877"));
        when(repository.aggregateForReport(filters, TransactionGrouping.PURPOSE)).thenReturn(
                new TransactionAggregatePage(List.of(new TransactionAggregatePage.Group(null, groupTotals)),
                        1, 1, 2, totals));

        mvc.perform(get(REPORTING_AGGREGATES).queryParam("groupBy", "purpose").queryParam("accountIban", IBAN)
                        .queryParam("from", DATE.toString()).queryParam("to", DATE.toString())
                        .queryParam("q", "Beleg").queryParam("page", "1").queryParam("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].key").value(nullValue()))
                .andExpect(jsonPath("$.items[0].count").isNumber())
                .andExpect(jsonPath("$.items[0].count").value(2))
                .andExpect(jsonPath("$.items[0].income").value("10.00"))
                .andExpect(jsonPath("$.items[0].expenses").value("-0.0000000123"))
                .andExpect(jsonPath("$.items[0].net").value("9.9999999877"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalGroups").value(2))
                .andExpect(jsonPath("$.totals.count").value(3))
                .andExpect(jsonPath("$.totals.income").value("10.00"))
                .andExpect(jsonPath("$.totals.expenses").value("-1.0000000123"))
                .andExpect(jsonPath("$.totals.net").value("8.9999999877"));
    }

    /**
     * Rejects invalid values for shared reporting parameters on both endpoints.
     *
     * @param parameter the invalid parameter name
     * @param value the invalid query value, or the empty string
     * @throws Exception if an MVC request cannot be executed
     */
    @ParameterizedTest
    @CsvSource({"accountIban,''", "from,''", "to,2026-02-29", "allowTypos,''", "allowTypos,1",
            "uncategorizedOnly,yes", "page,2147483647", "size,101"})
    void reportsInvalidSharedFiltersAsProblems(String parameter, String value) throws Exception {
        problem(mvc.perform(get(REPORTING_LIST).queryParam(parameter, value)), 400);
        problem(mvc.perform(get(REPORTING_AGGREGATES).queryParam("groupBy", "category")
                .queryParam(parameter, value)), 400);
        verifyNoInteractions(repository);
    }

    /**
     * Rejects missing or unrecognized grouping and reversed dates before querying the repository.
     *
     * @throws Exception if an MVC request cannot be executed
     */
    @Test
    void reportsInvalidGroupingAndReversedDatesAsProblems() throws Exception {
        problem(mvc.perform(get(REPORTING_AGGREGATES)), 400);
        problem(mvc.perform(get(REPORTING_AGGREGATES).queryParam("groupBy", "")), 400);
        problem(mvc.perform(get(REPORTING_AGGREGATES).queryParam("groupBy", "CATEGORY")), 400);
        problem(mvc.perform(get(REPORTING_LIST).queryParam("from", "2026-06-01").queryParam("to", "2026-05-31")), 400);
        verifyNoInteractions(repository);
    }

    /**
     * Creates an example transaction for a given own account, row hash, day, and amount.
     *
     * @param accountIban synthetic own account identifier
     * @param hash synthetic row hash
     * @param date example booking day
     * @param amount amount readable as a decimal number
     * @return the transaction the query port will return
     */
    private static Transaction newTransaction(String accountIban, String hash, LocalDate date, String amount) {
        return new Transaction(new TransactionKey(USER, accountIban, hash), date, new BigDecimal(amount), "EUR", null,
                "synthetic reference", "", "uncategorized", true, "example-version", null, STORED_AT);
    }

    /**
     * Checks the required problem fields and media type for an error response.
     *
     * @param response the response assertions for the request
     * @param code expected numerical HTTP status
     * @throws Exception if MVC cannot evaluate an assertion
     */
    private static void problem(ResultActions response, int code) throws Exception {
        response.andExpect(status().is(code))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value(code == 400 ? "Bad Request" : "Not Found"))
                .andExpect(jsonPath("$.status").value(code))
                .andExpect(jsonPath("$.detail").isString())
                .andExpect(jsonPath("$.detail").value(not("")))
                .andExpect(jsonPath("$.instance").isString());
    }
}
