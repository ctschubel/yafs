package com.yafs.classification.appservices.rest;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.yafs.classification.model.AdminErrorResponse;
import com.yafs.classification.model.ClassificationAdminRequests.AliasValues;
import com.yafs.classification.model.ClassificationAdminRequests.CategoryValues;
import com.yafs.classification.model.ClassificationAdminRequests.CreateCategory;
import com.yafs.classification.model.ClassificationAdminRequests.RuleValues;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationConfig.Alias;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.model.ClassificationConfig.Rule;
import com.yafs.classification.model.ConfigValidationException;
import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.repository.RuleSetStore;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Pattern;

import static com.yafs.classification.model.ClassificationAdminRequests.RESOURCE_ID;

/**
 * Serves the local classification administration API. Writes validate and replace a full rule snapshot
 * using the supplied {@code If-Match} version.
 */
@OpenAPIDefinition(info = @Info(title = "YAFS Classification Admin API", version = "0.1.0",
        description = "Manages the active configuration of a Classification instance. Successful writes "
                + "validate and activate the full rule set. Use its ETag as If-Match for the next write."))
@Tag(name = "Classification Admin")
@RestController
@RequestMapping(path = ClassificationAdminController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
public class ClassificationAdminController {
    /** Base path for administration requests and resource locations. */
    static final String PATH = "/api/v1/admin/classification";
    private static final String VERSION_PATTERN = "^\"[0-9a-f]{64}\"$";
    private static final String VERSION_DESCRIPTION = "Strong ETag of the complete rule set.";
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
    @Operation(operationId = "getClassificationConfig", summary = "Export the active rule set")
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = ClassificationConfig.class)),
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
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
    @Operation(operationId = "listClassificationCategories", summary = "List active and retired categories")
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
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
    @Operation(operationId = "getClassificationCategory", summary = "Read a category")
    @ResourceNotFound
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @GetMapping("/categories/{id}")
    public ResponseEntity<Category> getCategory(
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id) {
        return get(CATEGORIES, id);
    }

    /**
     * Adds an active category to the current snapshot.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param body JSON object containing the category ID and display name
     * @return the new category with its location and the new configuration ETag
     */
    @Operation(operationId = "createClassificationCategory", summary = "Create an active category",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = CreateCategory.class))))
    @VersionedWrite
    @CatalogConflict
    @ApiResponse(responseCode = "201", description = "Resource created.", useReturnTypeSchema = true,
            headers = {
                @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                        schema = @Schema(type = "string", pattern = VERSION_PATTERN)),
                @Header(name = HttpHeaders.LOCATION, description = "Path to the created resource.",
                        schema = @Schema(type = "string"))
            })
    @PostMapping(path = "/categories", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Category> createCategory(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @RequestBody byte[] body) {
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
    @Operation(operationId = "updateClassificationCategory", summary = "Update a category display name",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = CategoryValues.class))))
    @VersionedWrite
    @ResourceNotFound
    @CatalogConflict
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @PutMapping(path = "/categories/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Category> updateCategory(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id,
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
    @Operation(operationId = "deleteClassificationCategory", summary = "Retire a category and retain its ID")
    @VersionedWrite
    @ResourceNotFound
    @CatalogConflict
    @ApiResponse(responseCode = "204", description = "Change applied.", content = @Content,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @DeleteMapping("/categories/{id}")
    public ResponseEntity<Void> retireCategory(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id) {
        Edit<Category> edit = update(expected(headers), CATEGORIES, id,
                old -> new Category(id, old.displayName(), "retired"));
        return ResponseEntity.noContent().eTag(edit.version()).build();
    }

    /**
     * Lists the configured classification rules.
     *
     * @return the rules and the current configuration ETag
     */
    @Operation(operationId = "listClassificationRules", summary = "List classification rules")
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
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
    @Operation(operationId = "getClassificationRule", summary = "Read a classification rule")
    @ResourceNotFound
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @GetMapping("/rules/{id}")
    public ResponseEntity<Rule> getRule(
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id) {
        return get(RULES, id);
    }

    /**
     * Adds a rule after validating its target category, priority, and conditions.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param body JSON object containing the rule ID and rule definition
     * @return the created rule with its location and the new configuration ETag
     */
    @Operation(operationId = "createClassificationRule", summary = "Create a classification rule",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = Rule.class))))
    @VersionedWrite
    @CatalogConflict
    @ApiResponse(responseCode = "201", description = "Resource created.", useReturnTypeSchema = true,
            headers = {
                @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                        schema = @Schema(type = "string", pattern = VERSION_PATTERN)),
                @Header(name = HttpHeaders.LOCATION, description = "Path to the created resource.",
                        schema = @Schema(type = "string"))
            })
    @PostMapping(path = "/rules", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Rule> createRule(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @RequestBody byte[] body) {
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
    @Operation(operationId = "updateClassificationRule", summary = "Replace a classification rule",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RuleValues.class))))
    @VersionedWrite
    @ResourceNotFound
    @CatalogConflict
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @PutMapping(path = "/rules/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Rule> updateRule(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id,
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
    @Operation(operationId = "deleteClassificationRule", summary = "Delete a classification rule")
    @VersionedWrite
    @ResourceNotFound
    @ApiResponse(responseCode = "204", description = "Change applied.", content = @Content,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @DeleteMapping("/rules/{id}")
    public ResponseEntity<Void> deleteRule(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id) {
        return delete(expected(headers), RULES, id);
    }

    /**
     * Lists the configured counterparty aliases.
     *
     * @return the aliases and the current configuration ETag
     */
    @Operation(operationId = "listClassificationAliases", summary = "List counterparty aliases")
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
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
    @Operation(operationId = "getClassificationAlias", summary = "Read a counterparty alias")
    @ResourceNotFound
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @GetMapping("/aliases/{id}")
    public ResponseEntity<Alias> getAlias(
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id) {
        return get(ALIASES, id);
    }

    /**
     * Adds a counterparty name mapping to the current configuration.
     *
     * @param headers request headers containing the expected {@code If-Match} value
     * @param body JSON object containing the alias ID, name, and canonical name
     * @return the created alias with its location and the new configuration ETag
     */
    @Operation(operationId = "createClassificationAlias", summary = "Create a counterparty alias",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = Alias.class))))
    @VersionedWrite
    @CatalogConflict
    @ApiResponse(responseCode = "201", description = "Resource created.", useReturnTypeSchema = true,
            headers = {
                @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                        schema = @Schema(type = "string", pattern = VERSION_PATTERN)),
                @Header(name = HttpHeaders.LOCATION, description = "Path to the created resource.",
                        schema = @Schema(type = "string"))
            })
    @PostMapping(path = "/aliases", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Alias> createAlias(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @RequestBody byte[] body) {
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
    @Operation(operationId = "updateClassificationAlias", summary = "Replace a counterparty alias",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AliasValues.class))))
    @VersionedWrite
    @ResourceNotFound
    @CatalogConflict
    @ApiResponse(responseCode = "200", description = "Current resource representation.",
            useReturnTypeSchema = true,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @PutMapping(path = "/aliases/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Alias> updateAlias(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id,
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
    @Operation(operationId = "deleteClassificationAlias", summary = "Delete a counterparty alias")
    @VersionedWrite
    @ResourceNotFound
    @ApiResponse(responseCode = "204", description = "Change applied.", content = @Content,
            headers = @Header(name = HttpHeaders.ETAG, description = VERSION_DESCRIPTION,
                    schema = @Schema(type = "string", pattern = VERSION_PATTERN)))
    @DeleteMapping("/aliases/{id}")
    public ResponseEntity<Void> deleteAlias(
            @Parameter(hidden = true) @RequestHeader HttpHeaders headers,
            @Parameter(schema = @Schema(pattern = RESOURCE_ID)) @PathVariable("id") String id) {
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
     * Reads the priority and conditions from a rule request. Rejects invalid JSON types.
     */
    private static Rule rule(String id, JsonNode body) {
        JsonNode priority = body.path("priority");
        if (!priority.isIntegralNumber() || !priority.canConvertToInt()) {
            throw invalidRequest("priority must be a 32-bit integer.");
        }
        return new Rule(id, text(body, "categoryId"), priority.intValue(), optionalText(body, "counterpartyEquals"),
                optionalTextList(body, "counterpartyContainsPhrases"), optionalText(body, "purposeContainsPhrase"),
                optionalText(body, "amountDirection"));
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

    /**
     * Reads an optional array of strings. Rejects explicit nulls, non-array values, and non-string entries.
     */
    private static List<String> optionalTextList(JsonNode body, String field) {
        JsonNode value = body.path(field);
        if (value.isMissingNode()) {
            return null;
        }
        if (!value.isArray()) {
            throw invalidRequest(field + " must be an array of strings.");
        }
        List<String> entries = new ArrayList<>();
        for (JsonNode entry : value) {
            if (!entry.isTextual()) {
                throw invalidRequest(field + " must contain only strings.");
            }
            entries.add(entry.textValue());
        }
        return entries;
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

    /** Documents the version precondition and error responses shared by all writes. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Parameter(name = HttpHeaders.IF_MATCH, in = ParameterIn.HEADER, required = true,
            description = "Exactly one strong ETag for the expected rule set.",
            schema = @Schema(type = "string", pattern = VERSION_PATTERN))
    @ApiResponses({
        @ApiResponse(responseCode = "400", description = "Malformed request or version header.",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = AdminErrorResponse.class))),
        @ApiResponse(responseCode = "412", description = "The expected version is stale. Read the current rule set.",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = AdminErrorResponse.class))),
        @ApiResponse(responseCode = "428", description = "The If-Match header is required.",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = AdminErrorResponse.class)))
    })
    private @interface VersionedWrite {}

    /** Documents lookup failures for operations targeting one catalog resource. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @ApiResponse(responseCode = "404", description = "The resource ID is unknown.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = AdminErrorResponse.class)))
    private @interface ResourceNotFound {}

    /** Documents catalog conflicts such as duplicate IDs, priorities, and invalid category references. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @ApiResponse(responseCode = "409", description = "The change conflicts with the active catalog.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = AdminErrorResponse.class)))
    private @interface CatalogConflict {}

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
