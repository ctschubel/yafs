package com.yafs.persistence.appservices.rest;

import static com.yafs.persistence.model.rest.TransactionResponse.ACCOUNT_IBAN_PATTERN;
import static com.yafs.persistence.model.rest.TransactionResponse.BOOKING_DATE_PATTERN;
import static com.yafs.persistence.model.rest.TransactionResponse.TRANSACTION_ID_PATTERN;

import com.yafs.persistence.model.BookingListOptions;
import com.yafs.persistence.model.ReportingQuery;
import com.yafs.persistence.model.TransactionGrouping;
import com.yafs.persistence.model.TransactionKey;
import com.yafs.persistence.model.TransactionQuery;
import com.yafs.persistence.model.rest.TransactionAggregatePageResponse;
import com.yafs.persistence.model.rest.TransactionPageResponse;
import com.yafs.persistence.model.rest.TransactionProblem;
import com.yafs.persistence.model.rest.TransactionResponse;
import com.yafs.persistence.repository.TransactionRepository;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;

/** Serves user-scoped reads and cross-user reports of stored transactions. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@OpenAPIDefinition(info = @Info(title = "YAFS Persistence API", version = "0.1.0",
        description = "Read stored bookings by user ID and run reports across all users, without authentication."))
@ApiResponse(responseCode = "400", description = "Missing or invalid booking lookup parameters.",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = TransactionProblem.class)))
public class TransactionController {
    private static final String USER_HEADER = "X-User-Id";
    private static final String USER_DESCRIPTION = "Case-sensitive user ID. Surrounding whitespace is removed.";
    private static final String DEFAULT_PAGE = "0";
    private static final String DEFAULT_SIZE = "50";
    private static final Pattern BOOKING_DATE = Pattern.compile(BOOKING_DATE_PATTERN);

    private final TransactionRepository repository;

    /**
     * Creates the controller for a repository of stored transactions.
     *
     * @param repository the transaction query port
     */
    public TransactionController(TransactionRepository repository) {
        this.repository = repository;
    }

    /**
     * Reads a transaction by its full user, account, and row hash key.
     *
     * @param userId the user ID from the required header
     * @param transactionId the lowercase SHA-256 row hash
     * @param accountIban the user's own normalized account IBAN
     * @return the transaction represented in HTTP JSON
     * @throws ResponseStatusException if the key is invalid or no match exists
     */
    @Operation(operationId = "getBooking", summary = "Get a stored booking",
            description = "The user ID, own account IBAN, and row hash form the booking key.")
    @ApiResponse(responseCode = "200", description = "Stored booking.", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "No booking exists for the full key.",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = TransactionProblem.class)))
    @GetMapping("/transactions/{transactionId}")
    public TransactionResponse getTransaction(
            @Parameter(description = USER_DESCRIPTION, schema = @Schema(minLength = 1))
            @RequestHeader(USER_HEADER) String userId,
            @Parameter(description = "SHA-256 row hash.", schema = @Schema(pattern = TRANSACTION_ID_PATTERN))
            @PathVariable("transactionId") String transactionId,
            @Parameter(description = "Own account IBAN.", schema = @Schema(pattern = ACCOUNT_IBAN_PATTERN))
            @RequestParam("accountIban") String accountIban) {
        TransactionKey key;
        try {
            key = new TransactionKey(userId.strip(), accountIban, transactionId);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
        return repository.findById(key).map(TransactionResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No booking exists for the specified key."));
    }

    /**
     * Reads a page ordered by booking day descending, then own IBAN and row hash ascending.
     *
     * @param userId the user ID from the required header
     * @param accountIban optional exact own-account filter
     * @param from optional inclusive first booking day
     * @param to optional inclusive last booking day
     * @param page optional zero-based page index, defaults to zero
     * @param size optional page size, defaults to fifty
     * @return the requested page with the total number of matches across all pages
     * @throws ResponseStatusException if a filter or pagination parameter is invalid
     */
    @Operation(operationId = "listBookings", summary = "List stored bookings for a user",
            description = """
                    Sort order is booking day descending, then own account IBAN and row hash ascending.
                    All supplied filters apply together. Omit the account for all accounts of the user.
                    Omitted date boundaries leave the range open. The from date must not follow the to date.
                    The product of page and size must be at most 2147483647.
                    """)
    @ApiResponse(responseCode = "200", description = "Page of matching bookings, with empty items if none are on this page.",
            useReturnTypeSchema = true)
    @GetMapping("/transactions")
    public TransactionPageResponse listTransactions(
            @Parameter(description = USER_DESCRIPTION, schema = @Schema(minLength = 1))
            @RequestHeader(USER_HEADER) String userId,
            @Parameter(description = "Exact own-account IBAN filter.", schema = @Schema(pattern = ACCOUNT_IBAN_PATTERN))
            @RequestParam(name = "accountIban", required = false) String accountIban,
            @Parameter(description = "First included booking day.",
                    schema = @Schema(format = "date", pattern = BOOKING_DATE_PATTERN))
            @RequestParam(name = "from", required = false) String from,
            @Parameter(description = "Last included booking day.",
                    schema = @Schema(format = "date", pattern = BOOKING_DATE_PATTERN))
            @RequestParam(name = "to", required = false) String to,
            @Parameter(description = "Zero-based page index.",
                    schema = @Schema(type = "integer", format = "int32", minimum = "0", defaultValue = DEFAULT_PAGE))
            @RequestParam(name = "page", required = false) String page,
            @Parameter(description = "Maximum bookings on this page.", schema = @Schema(type = "integer",
                    format = "int32", minimum = "1", maximum = "100", defaultValue = DEFAULT_SIZE))
            @RequestParam(name = "size", required = false) String size) {
        TransactionQuery query;
        try {
            query = new TransactionQuery(userId.strip(), accountIban, bookingDate(from, "from"), bookingDate(to, "to"),
                    pageNumber(page, "page", DEFAULT_PAGE), pageNumber(size, "size", DEFAULT_SIZE));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
        return TransactionPageResponse.from(repository.findAll(query));
    }

    /**
     * Reads a filtered page of transactions across all users and accounts.
     *
     * @param parameters filters and pagination from the request query
     * @param flow optional amount direction
     * @param sortBy optional primary ordering field
     * @param order optional ascending or descending order
     * @return the ordered page and count of all matches
     * @throws ResponseStatusException if a filter or pagination parameter is invalid
     */
    @Operation(operationId = "listReportingTransactions", summary = "List stored bookings across all users",
            description = """
                    Applies the account, inclusive dates, and search filters before counting and paging.
                    Defaults to all amounts and descending booking day. The full booking key breaks ties.
                    The from date must not follow the to date, and page times size must be at most 2147483647.
                    """)
    @ApiResponse(responseCode = "200", description = "Page of matching bookings and the total matching count.",
            useReturnTypeSchema = true)
    @GetMapping("/reporting/transactions")
    public TransactionPageResponse listReportingTransactions(
            @ParameterObject @ModelAttribute(binding = false) ReportingParameters parameters,
            @Parameter(schema = @Schema(allowableValues = {"expenses", "all", "income"}, defaultValue = "all"))
            @RequestParam(name = "flow", required = false) String flow,
            @Parameter(schema = @Schema(allowableValues = {"date", "counterparty", "purpose", "category", "user", "account", "amount"},
                    defaultValue = "date"))
            @RequestParam(name = "sortBy", required = false) String sortBy,
            @Parameter(schema = @Schema(allowableValues = {"asc", "desc"}, defaultValue = "desc"))
            @RequestParam(name = "order", required = false) String order) {
        var defaults = BookingListOptions.DEFAULT;
        var options = new BookingListOptions(listOption(flow, "flow", defaults.flow()),
                listOption(sortBy, "sortBy", defaults.sortBy()), listOption(order, "order", defaults.order()));
        return TransactionPageResponse.from(repository.findForReport(parameters.toQuery(), options));
    }

    /**
     * Parses lower-case list options, applying the default only to omitted values.
     *
     * @param <E> the closed set of allowed choices
     * @param raw query value or null if omitted
     * @param parameter query parameter name for invalid-input responses
     * @param fallback default choice
     * @return the selected choice
     * @throws ResponseStatusException if the value is outside the documented choices
     */
    private static <E extends Enum<E>> E listOption(String raw, String parameter, E fallback) {
        if (raw == null) {
            return fallback;
        }
        for (E choice : fallback.getDeclaringClass().getEnumConstants()) {
            if (choice.name().toLowerCase(Locale.ROOT).equals(raw)) {
                return choice;
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + parameter + " value.");
    }

    /**
     * Groups the filtered cross-user selection and returns exact signed EUR totals.
     *
     * @param parameters filters and pagination from the request query
     * @param groupBy the stored field used to form groups
     * @return the ordered group page and the totals for all matching transactions
     * @throws ResponseStatusException if the grouping, a filter, or the pagination is invalid
     */
    @Operation(operationId = "getReportingTransactionAggregates", summary = "Group bookings across all users",
            description = """
                    Applies the shared account, date, category and search filters across both amount directions.
                    Groups by stored category, stored normalized counterparty, or purpose with surrounding whitespace removed.
                    Sorts by expenses ascending, then by binary group key ascending with missing keys last at a tie.
                    Totals describe all matching bookings, including when the page is empty.
                    """)
    @ApiResponse(responseCode = "200", description = "Page of groups and totals over all matching bookings.",
            useReturnTypeSchema = true)
    @GetMapping("/reporting/transaction-aggregates")
    public TransactionAggregatePageResponse getReportingTransactionAggregates(
            @ParameterObject @ModelAttribute(binding = false) ReportingParameters parameters,
            @Parameter(description = "Stored field used to group transactions.",
                    schema = @Schema(allowableValues = {"category", "counterparty", "purpose"}))
            @RequestParam("groupBy") String groupBy) {
        TransactionGrouping grouping = switch (groupBy) {
            case "category" -> TransactionGrouping.CATEGORY;
            case "counterparty" -> TransactionGrouping.COUNTERPARTY;
            case "purpose" -> TransactionGrouping.PURPOSE;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "groupBy must be category, counterparty, or purpose.");
        };
        return TransactionAggregatePageResponse.from(repository.aggregateForReport(parameters.toQuery(), grouping));
    }

    /**
     * Provides the query parameters shared by both reporting endpoints.
     *
     * @param accountIban optional exact own-account IBAN filter
     * @param from optional inclusive first booking day
     * @param to optional inclusive last booking day
     * @param q optional search text applied to the counterparty names and purpose
     * @param allowTypos optional boolean enabling one edit for eligible search terms, defaults to true
     * @param uncategorizedOnly optional boolean limiting results to the uncategorized category, defaults to false
     * @param page optional zero-based page index, defaults to zero
     * @param size optional page size, defaults to fifty
     */
    public record ReportingParameters(
            @Parameter(description = "Exact own-account IBAN filter across all users.",
                    schema = @Schema(pattern = ACCOUNT_IBAN_PATTERN))
            String accountIban,
            @Parameter(description = "First included booking day.",
                    schema = @Schema(format = "date", pattern = BOOKING_DATE_PATTERN))
            String from,
            @Parameter(description = "Last included booking day.",
                    schema = @Schema(format = "date", pattern = BOOKING_DATE_PATTERN))
            String to,
            @Parameter(description = "Each whitespace-delimited term must match in a counterparty name or the purpose.",
                    schema = @Schema(pattern = "^[^\\u0000]*$"))
            String q,
            @Parameter(description = "Allow one edit, including adjacent transposition, for alphanumeric terms of length four or more.",
                    schema = @Schema(type = "boolean", defaultValue = "true"))
            String allowTypos,
            @Parameter(description = "Limit the report to bookings whose stored category is uncategorized.",
                    schema = @Schema(type = "boolean", defaultValue = "false"))
            String uncategorizedOnly,
            @Parameter(description = "Zero-based page index.",
                    schema = @Schema(type = "integer", format = "int32", minimum = "0", defaultValue = DEFAULT_PAGE))
            String page,
            @Parameter(description = "Maximum bookings or groups on this page.",
                    schema = @Schema(type = "integer", format = "int32", minimum = "1", maximum = "100",
                            defaultValue = DEFAULT_SIZE))
            String size) {

        /**
         * Parses and validates a reporting query, applying defaults to omitted parameters.
         *
         * @return the validated repository query
         * @throws ResponseStatusException if any parameter is invalid
         */
        private ReportingQuery toQuery() {
            try {
                return new ReportingQuery(accountIban, bookingDate(from, "from"), bookingDate(to, "to"), q,
                        booleanParameter(allowTypos, "allowTypos", true),
                        booleanParameter(uncategorizedOnly, "uncategorizedOnly", false),
                        pageNumber(page, "page", DEFAULT_PAGE), pageNumber(size, "size", DEFAULT_SIZE));
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
            }
        }
    }

    /**
     * Parses a boolean query parameter while distinguishing omitted input from a blank value.
     *
     * @param value supplied value or null if omitted
     * @param parameter the parameter name for validation messages
     * @param defaultValue fallback value when the parameter is omitted
     * @return the supplied or default boolean
     * @throws IllegalArgumentException if the supplied value is neither true nor false
     */
    private static boolean booleanParameter(String value, String parameter, boolean defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(parameter + " must be true or false.");
        };
    }

    /**
     * Parses a supplied date using the four-digit format of the HTTP contract.
     *
     * @param value supplied date or null for an omitted boundary
     * @param parameter the name of the date parameter
     * @return the parsed date, or null if omitted
     * @throws IllegalArgumentException if the supplied value is blank, malformed, or not a calendar date
     */
    private static LocalDate bookingDate(String value, String parameter) {
        if (value == null) {
            return null;
        }
        if (!BOOKING_DATE.matcher(value).matches()) {
            throw new IllegalArgumentException(parameter + " must be a date in YYYY-MM-DD format.");
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException(parameter + " must be a valid calendar date.", invalid);
        }
    }

    /**
     * Reads one pagination parameter while distinguishing omitted input from a blank value.
     *
     * @param value supplied value or null if omitted
     * @param parameter the name of the pagination parameter
     * @param defaultValue fallback integer encoded in decimal
     * @return the requested or default integer
     * @throws IllegalArgumentException if the supplied value is not a 32-bit integer
     */
    private static int pageNumber(String value, String parameter, String defaultValue) {
        try {
            return Integer.parseInt(value == null ? defaultValue : value);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException(parameter + " must be a 32-bit integer.", invalid);
        }
    }

    /**
     * Maps a required header or query parameter missing at binding time to a problem response.
     *
     * @param request the failed HTTP request
     * @return the HTTP 400 problem response
     */
    @ExceptionHandler(MissingRequestValueException.class)
    private ResponseEntity<TransactionProblem> missingValue(HttpServletRequest request) {
        return problemResponse(HttpStatus.BAD_REQUEST, "A required header or query parameter is missing.",
                request.getRequestURI());
    }

    /**
     * Renders request validation and lookup errors as HTTP problem details.
     *
     * @param error the status and client-facing failure reason
     * @param request the failed HTTP request
     * @return the HTTP problem response
     */
    @ExceptionHandler(ResponseStatusException.class)
    private ResponseEntity<TransactionProblem> requestError(ResponseStatusException error, HttpServletRequest request) {
        return problemResponse(HttpStatus.valueOf(error.getStatusCode().value()), error.getReason(),
                request.getRequestURI());
    }

    /**
     * Builds an HTTP problem response for the given status and request path.
     *
     * @param status the HTTP status of the response
     * @param detail the client-facing description
     * @param requestPath the URI path of the request
     * @return the response with the problem JSON media type and matching status in the body
     */
    private static ResponseEntity<TransactionProblem> problemResponse(HttpStatus status, String detail, String requestPath) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new TransactionProblem("about:blank", status.getReasonPhrase(), status.value(), detail, requestPath));
    }
}
