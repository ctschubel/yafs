package com.yafs.classification.appservices.rest;

import com.yafs.classification.domain.impl.RuleSetCompilerImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.repository.impl.InMemoryRuleSetStore;
import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.repository.RuleSetStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.yafs.classification.appservices.rest.ClassificationAdminController.PATH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the administration API, including resource lifecycle, version preconditions, and concurrent
 * edits.
 */
class ClassificationAdminControllerTest {
    private static final String CATEGORY = """
            {"id":"transport","displayName":"Mobilität"}
            """;
    private static final String RULE = """
            {"id":"rail","categoryId":"transport","priority":100,"purposeContainsPhrase":"Deutsche Bahn"}
            """;

    private final RuleSetCompiler compiler = new RuleSetCompilerImpl();
    private InMemoryRuleSetStore store;
    private MockMvc mvc;

    /** Starts each scenario with only the required fallback category. */
    @BeforeEach
    void startWithFallbackCategory() {
        ClassificationConfig initial = new ClassificationConfig(
                List.of(new Category("uncategorized", "Nicht kategorisiert", "active")), List.of(), List.of());
        store = new InMemoryRuleSetStore(compiler.compile(initial));
        mvc = mvc(store);
    }

    /** Verifies that retired categories stay readable and their IDs remain reserved. */
    @Test
    void categoriesRemainReadableAndTheirIdsRemainReservedAfterRetirement() throws Exception {
        String initial = version();
        String created = etag(send(post(PATH + "/categories"), initial, CATEGORY)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, PATH + "/categories/transport"))
                .andExpect(jsonPath("$.status").value("active")));
        assertThat(created).isNotEqualTo(initial);
        mvc.perform(get(PATH + "/categories/transport"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, created))
                .andExpect(jsonPath("$.displayName").value("Mobilität"));

        String updated = etag(send(put(PATH + "/categories/transport"), created, "{\"displayName\":\"Verkehr\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("transport"))
                .andExpect(jsonPath("$.displayName").value("Verkehr")));
        String used = etag(send(post(PATH + "/rules"), updated, RULE).andExpect(status().isCreated()));
        mvc.perform(delete(PATH + "/categories/transport").header(HttpHeaders.IF_MATCH, used))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("conflict"));
        mvc.perform(delete(PATH + "/categories/uncategorized").header(HttpHeaders.IF_MATCH, used))
                .andExpect(status().isConflict());
        assertThat(version()).isEqualTo(used);

        String unused = etag(mvc.perform(delete(PATH + "/rules/rail").header(HttpHeaders.IF_MATCH, used))
                .andExpect(status().isNoContent()));
        String retired = etag(mvc.perform(delete(PATH + "/categories/transport").header(HttpHeaders.IF_MATCH, unused))
                .andExpect(status().isNoContent()));
        mvc.perform(get(PATH + "/categories"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, retired))
                .andExpect(jsonPath("$[?(@.id == 'transport')].status").value(contains("retired")));
        mvc.perform(get(PATH + "/categories/transport"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("retired"));
        send(post(PATH + "/categories"), retired, CATEGORY).andExpect(status().isConflict());
        send(post(PATH + "/rules"), retired, RULE).andExpect(status().isConflict());
        assertThat(version()).isEqualTo(retired);
    }

    /** Exercises the rule lifecycle and checks that two rules cannot share a priority. */
    @Test
    void rulesSupportCrudAndRejectDuplicatePriorities() throws Exception {
        String category = etag(send(post(PATH + "/categories"), version(), CATEGORY).andExpect(status().isCreated()));
        String added = etag(send(post(PATH + "/rules"), category, RULE)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, PATH + "/rules/rail"))
                .andExpect(jsonPath("$.counterpartyEquals").doesNotHaveJsonPath()));
        mvc.perform(get(PATH + "/rules"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, added))
                .andExpect(jsonPath("$[0].id").value("rail"));
        send(post(PATH + "/rules"), added, RULE.replace("\"rail\"", "\"other\""))
                .andExpect(status().isConflict());

        String updated = etag(send(put(PATH + "/rules/rail"), added, """
                {"categoryId":"transport","priority":200,"counterpartyEquals":"Bahn","amountDirection":"negative"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.id").value("rail")));
        mvc.perform(get(PATH + "/rules/rail"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, updated))
                .andExpect(jsonPath("$.priority").value(200))
                .andExpect(jsonPath("$.purposeContainsPhrase").doesNotHaveJsonPath());
        mvc.perform(delete(PATH + "/rules/rail").header(HttpHeaders.IF_MATCH, updated))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.ETAG, category));
        mvc.perform(get(PATH + "/rules/rail"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
        mvc.perform(delete(PATH + "/rules/rail").header(HttpHeaders.IF_MATCH, category))
                .andExpect(status().isNotFound());
    }

    /** Verifies that a rule with alternative phrases can be created, updated, and reloaded from export. */
    @Test
    void acceptsAndActivatesCounterpartyPhraseLists() throws Exception {
        String path = PATH + "/rules";
        String rule = """
                {"id":"rail","categoryId":"transport","priority":100,
                 "counterpartyContainsPhrases":["Deutsche Bahn","FlixTrain"]}
                """;
        String category = etag(send(post(PATH + "/categories"), version(), CATEGORY)
                .andExpect(status().isCreated()));
        String added = etag(send(post(path), category, rule)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.counterpartyContainsPhrases", contains("Deutsche Bahn", "FlixTrain"))));
        assertThat(store.current().classify("Ticket FlixTrain", null, BigDecimal.TEN).categoryId())
                .isEqualTo("transport");

        String updated = etag(send(put(path + "/rail"), added, """
                {"categoryId":"transport","priority":100,"counterpartyContainsPhrases":["Eurostar","Thalys"]}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.counterpartyContainsPhrases", contains("Eurostar", "Thalys"))));
        assertThat(store.current().classify("Ticket FlixTrain", null, BigDecimal.TEN).categoryId())
                .isEqualTo("uncategorized");
        byte[] exported = mvc.perform(get(PATH + "/config")).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, updated))
                .andReturn().getResponse().getContentAsByteArray();
        PreparedRuleSet reloaded = compiler.read(new ByteArrayInputStream(exported));
        assertThat(updated).isEqualTo('"' + reloaded.version() + '"');
        assertThat(reloaded.classify("Thalys Ticket", null, BigDecimal.TEN).categoryId()).isEqualTo("transport");
    }

    /**
     * Rejects invalid phrase lists without replacing the active snapshot.
     *
     * @param jsonValue JSON value submitted in the rule request
     */
    @ParameterizedTest
    @ValueSource(strings = {"null", "\"REWE\"", "[]", "[null]", "[7]", "[\"  \"]"})
    void rejectsMalformedCounterpartyPhraseLists(String jsonValue) throws Exception {
        String initial = version();
        send(post(PATH + "/rules"), initial, """
                {"id":"sample","categoryId":"uncategorized","priority":1,"counterpartyContainsPhrases":%s}
                """.formatted(jsonValue)).andExpect(status().isBadRequest());
        assertThat(version()).isEqualTo(initial);
    }

    /** Exercises alias CRUD and round-trips the exported JSON through the startup compiler. */
    @Test
    void aliasesSupportCrudAndExportCanBeCompiledAsStartConfiguration() throws Exception {
        String initial = version();
        String added = etag(send(post(PATH + "/aliases"), initial, """
                {"id":"rail","name":"DB","canonicalName":"Deutsche Bahn"}
                """).andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, PATH + "/aliases/rail")));
        mvc.perform(get(PATH + "/aliases"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, added))
                .andExpect(jsonPath("$[0].name").value("DB"));
        send(post(PATH + "/aliases"), added, """
                {"id":"other","name":"  ｄｂ ","canonicalName":"another"}
                """).andExpect(status().isConflict());

        String updated = etag(send(put(PATH + "/aliases/rail"), added, """
                {"name":"DB AG","canonicalName":"Deutsche Bahn"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("DB AG")));
        mvc.perform(get(PATH + "/aliases/rail"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, updated))
                .andExpect(jsonPath("$.canonicalName").value("Deutsche Bahn"));

        byte[] exported = mvc.perform(get(PATH + "/config"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.ETAG, updated))
                .andReturn().getResponse().getContentAsByteArray();
        PreparedRuleSet reloaded = compiler.compile(new ObjectMapper().readValue(exported, ClassificationConfig.class));
        assertThat(updated).isEqualTo('"' + reloaded.version() + '"');
        assertThat(exported).isEqualTo(reloaded.canonicalJson());

        mvc.perform(delete(PATH + "/aliases/rail").header(HttpHeaders.IF_MATCH, updated))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.ETAG, initial));
        mvc.perform(get(PATH + "/aliases/rail")).andExpect(status().isNotFound());
    }

    /** Verifies that malformed requests and failed preconditions preserve the active snapshot. */
    @Test
    void invalidPreconditionsAndRequestsLeaveTheActiveConfigurationAlone() throws Exception {
        String initial = version();
        mvc.perform(post(PATH + "/categories").contentType(MediaType.APPLICATION_JSON).content(CATEGORY))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("version_required"));
        for (String invalid : List.of("*", "W/" + initial, initial + ", " + initial, "unquoted")) {
            send(post(PATH + "/categories"), invalid, CATEGORY)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_request"));
        }
        mvc.perform(post(PATH + "/categories").header(HttpHeaders.IF_MATCH, initial, initial)
                        .contentType(MediaType.APPLICATION_JSON).content(CATEGORY))
                .andExpect(status().isBadRequest());
        send(post(PATH + "/categories"), '"' + "0".repeat(64) + '"', CATEGORY)
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("version_conflict"));
        send(post(PATH + "/categories"), initial, "{")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_request"));
        send(post(PATH + "/categories"), initial, CATEGORY + "{}")
                .andExpect(status().isBadRequest());
        send(post(PATH + "/categories"), initial, """
                {"id":"transport","id":"other","displayName":"Mobilität"}
                """).andExpect(status().isBadRequest());
        send(post(PATH + "/categories"), initial, """
                {"id":"transport","displayName":123}
                """).andExpect(status().isBadRequest());
        send(post(PATH + "/rules"), initial, """
                {"id":"rail","categoryId":"uncategorized","priority":5.2,"purposeContainsPhrase":"Text"}
                """).andExpect(status().isBadRequest());
        send(post(PATH + "/rules"), initial, """
                {"id":"rail","categoryId":"uncategorized","priority":5,"purposeContainsPhrase":null}
                """).andExpect(status().isBadRequest());
        send(post(PATH + "/rules"), initial, """
                {"id":"rail","categoryId":"uncategorized","priority":5,"purposeContainsPhrase":"  "}
                """).andExpect(status().isBadRequest());
        assertThat(version()).isEqualTo(initial);
    }

    /** Coordinates two competing edits and verifies that exactly one candidate becomes active. */
    @Test
    void racingChangesUsingTheSameVersionPublishExactlyOneCandidate() throws Exception {
        String initial = version();
        CyclicBarrier bothPrepared = new CyclicBarrier(2);
        RuleSetStore coordinatedStore = new RuleSetStore() {
            /** {@inheritDoc} */
            @Override
            public PreparedRuleSet current() {
                return store.current();
            }

            /**
             * Coordinates the writes at a barrier before delegating the atomic replacement to the real
             * store.
             */
            @Override
            public boolean replace(String expectedVersion, PreparedRuleSet replacement) {
                await(bothPrepared);
                return store.replace(expectedVersion, replacement);
            }
        };
        mvc = mvc(coordinatedStore);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> category = workers.submit(() -> send(post(PATH + "/categories"), initial, CATEGORY)
                    .andReturn().getResponse().getStatus());
            Future<Integer> alias = workers.submit(() -> send(post(PATH + "/aliases"), initial, """
                    {"id":"rail","name":"DB","canonicalName":"Deutsche Bahn"}
                    """).andReturn().getResponse().getStatus());
            assertThat(List.of(category.get(10, TimeUnit.SECONDS), alias.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 412);
            ClassificationConfig active = store.current().config();
            assertThat(active.categories().size() + active.aliases().size()).isEqualTo(2);
            assertThat(version()).isNotEqualTo(initial);
        } finally {
            workers.shutdownNow();
        }
    }

    /** Waits for both competing writers to reach the replacement barrier. */
    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while synchronizing test requests", error);
        } catch (BrokenBarrierException | TimeoutException error) {
            throw new IllegalStateException("Both requests must reach the conditional write", error);
        }
    }

    /** Builds a standalone MVC fixture backed by the supplied rule store. */
    private MockMvc mvc(RuleSetStore targetStore) {
        return MockMvcBuilders.standaloneSetup(new ClassificationAdminController(targetStore, compiler)).build();
    }

    /** Fetches the current configuration ETag and checks its strong ETag format. */
    private String version() throws Exception {
        String token = etag(mvc.perform(get(PATH + "/config")).andExpect(status().isOk()));
        assertThat(token).matches("\"[0-9a-f]{64}\"");
        return token;
    }

    /** Sends a conditional JSON request through the MVC fixture. */
    private ResultActions send(MockHttpServletRequestBuilder request, String etag, String body) throws Exception {
        return mvc.perform(request.header(HttpHeaders.IF_MATCH, etag)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Extracts the configuration ETag from an MVC response. */
    private static String etag(ResultActions response) throws Exception {
        return response.andReturn().getResponse().getHeader(HttpHeaders.ETAG);
    }
}
