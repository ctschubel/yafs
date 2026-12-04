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

@RestController
@RequestMapping(path = ClassificationAdminController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
public class ClassificationAdminController {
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

    public ClassificationAdminController(RuleSetStore store, RuleSetCompiler compiler) {
        this.store = store;
        this.compiler = compiler;
    }

    @GetMapping("/config")
    public ResponseEntity<byte[]> exportConfig() {
        PreparedRuleSet current = store.current();
        return ResponseEntity.ok().eTag(current.version()).body(current.canonicalJson());
    }

    @GetMapping("/categories")
    public ResponseEntity<List<Category>> listCategories() {
        return list(CATEGORIES);
    }

    @GetMapping("/categories/{id}")
    public ResponseEntity<Category> getCategory(@PathVariable("id") String id) {
        return get(CATEGORIES, id);
    }

    @PostMapping(path = "/categories", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Category> createCategory(@RequestHeader HttpHeaders headers, @RequestBody byte[] body) {
        PreparedRuleSet current = expected(headers);
        JsonNode payload = jsonObject(body);
        return create(current, CATEGORIES, new Category(text(payload, "id"), text(payload, "displayName"), "active"));
    }

    @PutMapping(path = "/categories/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Category> updateCategory(@RequestHeader HttpHeaders headers, @PathVariable("id") String id,
                                            @RequestBody byte[] body) {
        return update(expected(headers), CATEGORIES, id,
                old -> new Category(id, text(jsonObject(body), "displayName"), old.status())).ok();
    }

    @DeleteMapping("/categories/{id}")
    public ResponseEntity<Void> retireCategory(@RequestHeader HttpHeaders headers, @PathVariable("id") String id) {
        Edit<Category> edit = update(expected(headers), CATEGORIES, id,
                old -> new Category(id, old.displayName(), "retired"));
        return ResponseEntity.noContent().eTag(edit.version()).build();
    }

    @GetMapping("/rules")
    public ResponseEntity<List<Rule>> listRules() {
        return list(RULES);
    }

    @GetMapping("/rules/{id}")
    public ResponseEntity<Rule> getRule(@PathVariable("id") String id) {
        return get(RULES, id);
    }

    @PostMapping(path = "/rules", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Rule> createRule(@RequestHeader HttpHeaders headers, @RequestBody byte[] body) {
        PreparedRuleSet current = expected(headers);
        JsonNode payload = jsonObject(body);
        return create(current, RULES, rule(text(payload, "id"), payload));
    }

    @PutMapping(path = "/rules/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Rule> updateRule(@RequestHeader HttpHeaders headers, @PathVariable("id") String id,
                                    @RequestBody byte[] body) {
        return update(expected(headers), RULES, id, old -> rule(id, jsonObject(body))).ok();
    }

    @DeleteMapping("/rules/{id}")
    public ResponseEntity<Void> deleteRule(@RequestHeader HttpHeaders headers, @PathVariable("id") String id) {
        return delete(expected(headers), RULES, id);
    }

    @GetMapping("/aliases")
    public ResponseEntity<List<Alias>> listAliases() {
        return list(ALIASES);
    }

    @GetMapping("/aliases/{id}")
    public ResponseEntity<Alias> getAlias(@PathVariable("id") String id) {
        return get(ALIASES, id);
    }

    @PostMapping(path = "/aliases", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Alias> createAlias(@RequestHeader HttpHeaders headers, @RequestBody byte[] body) {
        PreparedRuleSet current = expected(headers);
        JsonNode payload = jsonObject(body);
        return create(current, ALIASES, alias(text(payload, "id"), payload));
    }

    @PutMapping(path = "/aliases/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Alias> updateAlias(@RequestHeader HttpHeaders headers, @PathVariable("id") String id,
                                     @RequestBody byte[] body) {
        return update(expected(headers), ALIASES, id, old -> alias(id, jsonObject(body))).ok();
    }

    @DeleteMapping("/aliases/{id}")
    public ResponseEntity<Void> deleteAlias(@RequestHeader HttpHeaders headers, @PathVariable("id") String id) {
        return delete(expected(headers), ALIASES, id);
    }

    @ExceptionHandler(AdminError.class)
    private ResponseEntity<AdminErrorResponse> adminError(AdminError error) {
        return errorResponse(error.status, error.code, error.getMessage());
    }

    @ExceptionHandler(ConfigValidationException.class)
    private ResponseEntity<AdminErrorResponse> invalidConfig(ConfigValidationException error) {
        if (error.conflict()) {
            return errorResponse(HttpStatus.CONFLICT, "conflict", error.getMessage());
        }
        return errorResponse(HttpStatus.BAD_REQUEST, "invalid_request", error.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    private ResponseEntity<AdminErrorResponse> invalidJson() {
        return errorResponse(HttpStatus.BAD_REQUEST, "invalid_request", "Expected a JSON request body.");
    }

    private static ResponseEntity<AdminErrorResponse> errorResponse(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new AdminErrorResponse(code, message));
    }

    private <T> ResponseEntity<List<T>> list(Resource<T> resource) {
        PreparedRuleSet current = store.current();
        return ResponseEntity.ok().eTag(current.version()).body(resource.entries().apply(current.config()));
    }

    private <T> ResponseEntity<T> get(Resource<T> resource, String id) {
        PreparedRuleSet current = store.current();
        List<T> entries = resource.entries().apply(current.config());
        return ResponseEntity.ok().eTag(current.version()).body(entries.get(indexOf(resource, entries, id)));
    }

    private <T> ResponseEntity<T> create(PreparedRuleSet current, Resource<T> resource, T value) {
        List<T> entries = new ArrayList<>(resource.entries().apply(current.config()));
        entries.add(value);
        PreparedRuleSet replacement = save(current, resource, entries);
        return ResponseEntity.created(URI.create(PATH + resource.path() + "/" + resource.id().apply(value)))
                .eTag(replacement.version()).body(value);
    }

    private <T> Edit<T> update(PreparedRuleSet current, Resource<T> resource, String id, Function<T, T> change) {
        List<T> entries = new ArrayList<>(resource.entries().apply(current.config()));
        int index = indexOf(resource, entries, id);
        T value = change.apply(entries.get(index));
        entries.set(index, value);
        return new Edit<>(save(current, resource, entries).version(), value);
    }

    private <T> ResponseEntity<Void> delete(PreparedRuleSet current, Resource<T> resource, String id) {
        List<T> entries = new ArrayList<>(resource.entries().apply(current.config()));
        entries.remove(indexOf(resource, entries, id));
        return ResponseEntity.noContent().eTag(save(current, resource, entries).version()).build();
    }

    private <T> PreparedRuleSet save(PreparedRuleSet current, Resource<T> resource, List<T> entries) {
        PreparedRuleSet replacement = compiler.compile(resource.replaceEntries().apply(current.config(), entries));
        if (!store.replace(current.version(), replacement)) {
            throw versionConflict();
        }
        return replacement;
    }

    private static <T> int indexOf(Resource<T> resource, List<T> entries, String id) {
        for (int index = 0; index < entries.size(); index++) {
            if (id.equals(resource.id().apply(entries.get(index)))) {
                return index;
            }
        }
        throw new AdminError(HttpStatus.NOT_FOUND, "not_found", "No resource with that ID exists.");
    }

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

    private static Rule rule(String id, JsonNode body) {
        JsonNode priority = body.path("priority");
        if (!priority.isIntegralNumber() || !priority.canConvertToInt()) {
            throw invalidRequest("priority must be a 32-bit integer.");
        }
        return new Rule(id, text(body, "categoryId"), priority.intValue(), optionalText(body, "counterpartyEquals"),
                optionalText(body, "purposeContainsPhrase"), optionalText(body, "amountDirection"));
    }

    private static Alias alias(String id, JsonNode body) {
        return new Alias(id, text(body, "name"), text(body, "canonicalName"));
    }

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

    private static String text(JsonNode body, String field) {
        JsonNode value = body.path(field);
        if (!value.isTextual()) {
            throw invalidRequest(field + " must be a string.");
        }
        return value.textValue();
    }

    private static String optionalText(JsonNode body, String field) {
        return body.has(field) ? text(body, field) : null;
    }

    private static AdminError invalidRequest(String message) {
        return new AdminError(HttpStatus.BAD_REQUEST, "invalid_request", message);
    }

    private static AdminError versionConflict() {
        return new AdminError(HttpStatus.PRECONDITION_FAILED, "version_conflict",
                "The expected configuration is stale. Read the current configuration.");
    }

    private record Resource<T>(String path, Function<T, String> id,
                               Function<ClassificationConfig, List<T>> entries,
                               BiFunction<ClassificationConfig, List<T>, ClassificationConfig> replaceEntries) {
    }

    private record Edit<T>(String version, T value) {
        public ResponseEntity<T> ok() {
            return ResponseEntity.ok().eTag(version).body(value);
        }
    }

    private static final class AdminError extends RuntimeException {
        private final HttpStatus status;
        private final String code;

        private AdminError(HttpStatus status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }
}
