package com.yafs.classification.appservices.rest;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.yafs.classification.model.AdminErrorResponse;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationConfig.Alias;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.model.ClassificationConfig.Rule;
import com.yafs.classification.model.ConfigValidationException;
import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.repository.RuleSetStore;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Serves the local classification administration API. Writes validate and replace a full rule snapshot
 * using the supplied {@code If-Match} version.
 */
@RestController
@RequestMapping(path = ClassificationAdminController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
public class ClassificationAdminController {
    /** Base path for administration requests and resource locations. */
    static final String PATH = "/api/v1/admin/classification";
    private static final Pattern ETAG = Pattern.compile("\"[0-9a-f]{64}\"");
    private static final ObjectReader JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build().readerFor(JsonNode.class);
    private static final Resource<Category> CATEGORIES = new Resource<>(
            "/categories", Category::id, ClassificationConfig::categories,
            (config, entries) -> new ClassificationConfig(entries, config.rules(), config.aliases()));
    private static final Resource<Rule> RULES = new Resource<>(
            "/rules", Rule::id, ClassificationConfig::rules,
            (config, entries) -> new ClassificationConfig(config.categories(), entries, config.aliases()));
    private static final Resource<Alias> ALIASES = new Resource<>(
            "/aliases", Alias::id, ClassificationConfig::aliases,
            (config, entries) -> new ClassificationConfig(config.categories(), config.rules(), entries));

    private final RuleSetStore store;
    private final RuleSetCompiler compiler;

    /**
     * Creates the classification administration controller.
     *
     * @param store source of the active rule snapshot and destination for validated edits
     * @param compiler validator and compiler for candidate snapshots
     */
    public ClassificationAdminController(RuleSetStore store, RuleSetCompiler compiler) {
        this.store = store;
        this.compiler = compiler;
    }

    /**
     * Exports a complete configuration suitable for use as a startup file.
     *
     * @return canonical JSON and its version as a strong ETag
     */
    @GetMapping("/config")
    public ResponseEntity<byte[]> exportConfig() {
        PreparedRuleSet current = store.current();
        return ResponseEntity.ok().eTag(current.version()).body(current.canonicalJson());
    }

    /**
     * Lists active and retired categories.
     *
     * @return the categories and the current configuration ETag
     */
    @GetMapping("/categories")
    public ResponseEntity<List<Category>> listCategories() {
        return list(CATEGORIES);
    }

    /**
     * Reads a category by its stable identifier.
     *
     * @param id the category ID
     * @return the category and its configuration ETag
     */
    @GetMapping("/categories/{id}")
    public ResponseEntity<Category> getCategory(@PathVariable("id") String id) {
        return get(CATEGORIES, id);
    }

    /**
     * Adds an active category to the current snapshot.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param body JSON object containing the category ID and display name
     * @return the new category with its location and the new configuration ETag
     */
    @PostMapping(path = "/categories", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Category> createCategory(@RequestHeader HttpHeaders headers, @RequestBody byte[] body) {
        PreparedRuleSet current = expected(headers);
        JsonNode payload = jsonObject(body);
        return create(current, CATEGORIES, new Category(text(payload, "id"), text(payload, "displayName"), "active"));
    }

    /**
     * Changes the display name of an existing category while keeping its identifier and status.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param id the category ID
     * @param body JSON object containing the new display name
     * @return the updated category and the new configuration ETag
     */
    @PutMapping(path = "/categories/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Category> updateCategory(@RequestHeader HttpHeaders headers, @PathVariable("id") String id,
                                            @RequestBody byte[] body) {
        return update(expected(headers), CATEGORIES, id,
                old -> new Category(id, text(jsonObject(body), "displayName"), old.status())).ok();
    }

    /**
     * Retires a category when its status change leaves the configuration valid. The identifier remains
     * reserved.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param id the category ID
     * @return an empty success response with the updated configuration ETag
     */
    @DeleteMapping("/categories/{id}")
    public ResponseEntity<Void> retireCategory(@RequestHeader HttpHeaders headers, @PathVariable("id") String id) {
        Edit<Category> edit = update(expected(headers), CATEGORIES, id,
                old -> new Category(id, old.displayName(), "retired"));
        return ResponseEntity.noContent().eTag(edit.version()).build();
    }

    /**
     * Lists the configured classification rules.
     *
     * @return the rules and the current configuration ETag
     */
    @GetMapping("/rules")
    public ResponseEntity<List<Rule>> listRules() {
        return list(RULES);
    }

    /**
     * Reads a rule by its stable identifier.
     *
     * @param id the rule ID
     * @return the rule and its configuration ETag
     */
    @GetMapping("/rules/{id}")
    public ResponseEntity<Rule> getRule(@PathVariable("id") String id) {
        return get(RULES, id);
    }

    /**
     * Adds a rule after validating its target category, priority, and conditions.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param body JSON object containing the rule ID and rule definition
     * @return the created rule with its location and the new configuration ETag
     */
    @PostMapping(path = "/rules", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Rule> createRule(@RequestHeader HttpHeaders headers, @RequestBody byte[] body) {
        PreparedRuleSet current = expected(headers);
        JsonNode payload = jsonObject(body);
        return create(current, RULES, rule(text(payload, "id"), payload));
    }

    /**
     * Replaces a rule definition using the identifier in the request path.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param id the rule ID
     * @param body JSON object containing the replacement rule definition
     * @return the updated rule and the new configuration ETag
     */
    @PutMapping(path = "/rules/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Rule> updateRule(@RequestHeader HttpHeaders headers, @PathVariable("id") String id,
                                    @RequestBody byte[] body) {
        return update(expected(headers), RULES, id, old -> rule(id, jsonObject(body))).ok();
    }

    /**
     * Removes an existing rule.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param id the rule ID
     * @return an empty success response with the updated configuration ETag
     */
    @DeleteMapping("/rules/{id}")
    public ResponseEntity<Void> deleteRule(@RequestHeader HttpHeaders headers, @PathVariable("id") String id) {
        return delete(expected(headers), RULES, id);
    }

    /**
     * Lists the configured counterparty aliases.
     *
     * @return the aliases and the current configuration ETag
     */
    @GetMapping("/aliases")
    public ResponseEntity<List<Alias>> listAliases() {
        return list(ALIASES);
    }

    /**
     * Reads a counterparty alias by its stable identifier.
     *
     * @param id the alias ID
     * @return the alias and its configuration ETag
     */
    @GetMapping("/aliases/{id}")
    public ResponseEntity<Alias> getAlias(@PathVariable("id") String id) {
        return get(ALIASES, id);
    }

    /**
     * Adds a counterparty name mapping to the current configuration.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param body JSON object containing the alias ID, name, and canonical name
     * @return the created alias with its location and the new configuration ETag
     */
    @PostMapping(path = "/aliases", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Alias> createAlias(@RequestHeader HttpHeaders headers, @RequestBody byte[] body) {
        PreparedRuleSet current = expected(headers);
        JsonNode payload = jsonObject(body);
        return create(current, ALIASES, alias(text(payload, "id"), payload));
    }

    /**
     * Replaces an alias definition using the identifier in the request path.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param id the alias ID
     * @param body JSON object containing the replacement name and canonical name
     * @return the updated alias and the new configuration ETag
     */
    @PutMapping(path = "/aliases/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Alias> updateAlias(@RequestHeader HttpHeaders headers, @PathVariable("id") String id,
                                     @RequestBody byte[] body) {
        return update(expected(headers), ALIASES, id, old -> alias(id, jsonObject(body))).ok();
    }

    /**
     * Removes an existing alias.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param id the alias ID
     * @return an empty success response with the updated configuration ETag
     */
    @DeleteMapping("/aliases/{id}")
    public ResponseEntity<Void> deleteAlias(@RequestHeader HttpHeaders headers, @PathVariable("id") String id) {
        return delete(expected(headers), ALIASES, id);
    }

    /** Renders a request or version error using its recorded HTTP status and error code. */
    @ExceptionHandler(AdminError.class)
    private ResponseEntity<AdminErrorResponse> adminError(AdminError error) {
        return errorResponse(error.status, error.code, error.getMessage());
    }

    /** Maps conflicting configuration entries to HTTP 409 and malformed entries to HTTP 400. */
    @ExceptionHandler(ConfigValidationException.class)
    private ResponseEntity<AdminErrorResponse> invalidConfig(ConfigValidationException error) {
        if (error.conflict()) {
            return errorResponse(HttpStatus.CONFLICT, "conflict", error.getMessage());
        }
        return errorResponse(HttpStatus.BAD_REQUEST, "invalid_request", error.getMessage());
    }

    /** Returns the standard invalid request response for an unreadable JSON body. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    private ResponseEntity<AdminErrorResponse> invalidJson() {
        return errorResponse(HttpStatus.BAD_REQUEST, "invalid_request", "Expected a JSON request body.");
    }

    /** Encodes an administration API error using the specified HTTP status and response body. */
    private static ResponseEntity<AdminErrorResponse> errorResponse(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new AdminErrorResponse(code, message));
    }

    /** Returns all entries for a resource from a single versioned snapshot. */
    private <T> ResponseEntity<List<T>> list(Resource<T> resource) {
        PreparedRuleSet current = store.current();
        return ResponseEntity.ok().eTag(current.version()).body(resource.entries().apply(current.config()));
    }

    /** Finds an entry and returns it with the version of the snapshot it came from. */
    private <T> ResponseEntity<T> get(Resource<T> resource, String id) {
        PreparedRuleSet current = store.current();
        List<T> entries = resource.entries().apply(current.config());
        return ResponseEntity.ok().eTag(current.version()).body(entries.get(indexOf(resource, entries, id)));
    }

    /** Validates and activates the configuration with a new entry, then builds its creation response. */
    private <T> ResponseEntity<T> create(PreparedRuleSet current, Resource<T> resource, T value) {
        List<T> entries = new ArrayList<>(resource.entries().apply(current.config()));
        entries.add(value);
        PreparedRuleSet replacement = save(current, resource, entries);
        return ResponseEntity.created(URI.create(PATH + resource.path() + "/" + resource.id().apply(value)))
                .eTag(replacement.version()).body(value);
    }

    /** Validates and activates the configuration with one entry replaced. */
    private <T> Edit<T> update(PreparedRuleSet current, Resource<T> resource, String id, Function<T, T> change) {
        List<T> entries = new ArrayList<>(resource.entries().apply(current.config()));
        int index = indexOf(resource, entries, id);
        T value = change.apply(entries.get(index));
        entries.set(index, value);
        return new Edit<>(save(current, resource, entries).version(), value);
    }

    /** Validates and activates the configuration with one entry removed. */
    private <T> ResponseEntity<Void> delete(PreparedRuleSet current, Resource<T> resource, String id) {
        List<T> entries = new ArrayList<>(resource.entries().apply(current.config()));
        entries.remove(indexOf(resource, entries, id));
        return ResponseEntity.noContent().eTag(save(current, resource, entries).version()).build();
    }

    /**
     * Compiles the full candidate and atomically replaces the expected snapshot. A concurrent change
     * raises a precondition failure.
     */
    private <T> PreparedRuleSet save(PreparedRuleSet current, Resource<T> resource, List<T> entries) {
        PreparedRuleSet replacement = compiler.compile(resource.replaceEntries().apply(current.config(), entries));
        if (!store.replace(current.version(), replacement)) {
            throw versionConflict();
        }
        return replacement;
    }

    /** Finds the entry index for an ID or raises the administration API's not-found error. */
    private static <T> int indexOf(Resource<T> resource, List<T> entries, String id) {
        for (int index = 0; index < entries.size(); index++) {
            if (id.equals(resource.id().apply(entries.get(index)))) {
                return index;
            }
        }
        throw new AdminError(HttpStatus.NOT_FOUND, "not_found", "No resource with that ID exists.");
    }

    /** Resolves a single strong {@code If-Match} ETag to its active snapshot before applying a write. */
    private PreparedRuleSet expected(HttpHeaders headers) {
        List<String> supplied = headers.get(HttpHeaders.IF_MATCH);
        if (supplied == null) {
            throw new AdminError(HttpStatus.PRECONDITION_REQUIRED, "version_required", "Supply the expected If-Match ETag.");
        }
        if (supplied.size() != 1 || !ETAG.matcher(supplied.get(0)).matches()) {
            throw invalidRequest("If-Match must contain exactly one strong configuration ETag.");
        }
        PreparedRuleSet current = store.current();
        if (!supplied.get(0).equals('"' + current.version() + '"')) {
            throw versionConflict();
        }
        return current;
    }

    /**
     * Reads a rule definition from a JSON object and validates the priority field's numeric
     * representation.
     */
    private static Rule rule(String id, JsonNode body) {
        JsonNode priority = body.path("priority");
        if (!priority.isIntegralNumber() || !priority.canConvertToInt()) {
            throw invalidRequest("priority must be a 32-bit integer.");
        }
        return new Rule(id, text(body, "categoryId"), priority.intValue(), optionalText(body, "counterpartyEquals"),
                optionalText(body, "purposeContainsPhrase"), optionalText(body, "amountDirection"));
    }

    /** Reads the alias source and canonical name from a JSON object. */
    private static Alias alias(String id, JsonNode body) {
        return new Alias(id, text(body, "name"), text(body, "canonicalName"));
    }

    /** Reads one JSON object and reports a generic request error for invalid bodies. */
    private static JsonNode jsonObject(byte[] body) {
        try {
            JsonNode object = JSON.readValue(body);
            if (object.isObject()) {
                return object;
            }
        } catch (IOException ignored) {
            // Report the same request error without echoing the submitted values.
        }
        throw invalidRequest("Expected a single JSON object.");
    }

    /** Returns a required textual field or reports a request error. */
    private static String text(JsonNode body, String field) {
        JsonNode value = body.path(field);
        if (!value.isTextual()) {
            throw invalidRequest(field + " must be a string.");
        }
        return value.textValue();
    }

    /**
     * Returns a textual field or {@code null} when the field is omitted. An explicit JSON null is invalid.
     */
    private static String optionalText(JsonNode body, String field) {
        return body.has(field) ? text(body, field) : null;
    }

    /** Builds an HTTP 400 error for malformed administration requests. */
    private static AdminError invalidRequest(String message) {
        return new AdminError(HttpStatus.BAD_REQUEST, "invalid_request", message);
    }

    /** Builds an HTTP 412 error for writes based on an outdated configuration version. */
    private static AdminError versionConflict() {
        return new AdminError(HttpStatus.PRECONDITION_FAILED, "version_conflict",
                "The expected configuration is stale. Read the current configuration.");
    }

    /**
     * Describes how a resource is identified, read, and replaced in a full configuration.
     *
     * @param <T> type of resource entry
     * @param path relative collection path
     * @param id function that reads an entry's ID
     * @param entries function that extracts the collection from a configuration
     * @param replaceEntries function that builds a configuration with a replacement collection
     */
    private record Resource<T>(String path, Function<T, String> id,
                               Function<ClassificationConfig, List<T>> entries,
                               BiFunction<ClassificationConfig, List<T>, ClassificationConfig> replaceEntries) {
    }

    /**
     * Result of an edit paired with the version that was activated.
     *
     * @param <T> type of the edited resource
     * @param version content version after the edit
     * @param value edited entry
     */
    private record Edit<T>(String version, T value) {
        /**
         * Builds the success response with the edited entry and the updated ETag.
         *
         * @return HTTP 200 with the new representation
         */
        public ResponseEntity<T> ok() {
            return ResponseEntity.ok().eTag(version).body(value);
        }
    }

    /** Carries an HTTP status and a structured error code for the controller's error responses. */
    private static final class AdminError extends RuntimeException {
        private final HttpStatus status;
        private final String code;

        /** Creates an administration request failure with the specified HTTP status and error code. */
        private AdminError(HttpStatus status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }
}
