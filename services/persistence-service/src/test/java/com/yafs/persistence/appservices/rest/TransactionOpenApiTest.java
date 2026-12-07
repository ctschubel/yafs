package com.yafs.persistence.appservices.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.yafs.persistence.repository.TransactionRepository;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Yaml;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Compares the running service's generated description with the central transaction contract. */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "spring.kafka.listener.auto-startup=false"
})
@AutoConfigureMockMvc
class TransactionOpenApiTest {
    private static final List<String> SCHEMA_KEYWORDS = List.of("type", "format", "pattern", "minLength", "minimum",
            "maximum", "default");

    @Autowired
    private MockMvc mvc;

    @MockBean
    private TransactionRepository repository;

    /**
     * Checks both generated descriptions for the same paths, parameters, responses, and schemas as the contract.
     *
     * @throws Exception if a document cannot be read or an MVC request fails
     */
    @Test
    void jsonAndYamlExposeTheCentralTransactionContract() throws Exception {
        JsonNode contract = Yaml.mapper().readTree(Path.of("../../contracts/http/persistence.openapi.yaml").toFile());
        JsonNode json = Json.mapper().readTree(mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        JsonNode yaml = Yaml.mapper().readTree(mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());

        for (JsonNode generated : List.of(json, yaml)) {
            assertThat(generated.at("/info/title")).isEqualTo(contract.at("/info/title"));
            assertThat(generated.at("/info/version")).isEqualTo(contract.at("/info/version"));
            assertThat(generated.path("security").size()).isZero();
            assertThat(fieldNames(generated.path("paths"))).isEqualTo(fieldNames(contract.path("paths")));
            for (String path : fieldNames(contract.path("paths"))) {
                JsonNode expected = contract.path("paths").path(path).path("get");
                JsonNode actual = generated.path("paths").path(path).path("get");
                assertThat(fieldNames(generated.path("paths").path(path))).containsExactly("get");
                assertThat(actual.path("operationId")).isEqualTo(expected.path("operationId"));
                assertThat(actual.path("security").size()).isZero();
                assertParameters(contract, expected.path("parameters"), generated, actual.path("parameters"));
                assertResponses(contract, expected.path("responses"), generated, actual.path("responses"));
            }
        }
    }

    /**
     * Checks the Swagger UI entry point and the UI page returned by the redirect target.
     *
     * @throws Exception if an MVC request fails
     */
    @Test
    void servesSwaggerUi() throws Exception {
        mvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", endsWith("/swagger-ui/index.html")));
        mvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Swagger UI")));
    }

    /**
     * Verifies request parameter locations, required flags, and schema constraints independently of their order.
     *
     * @param contract central OpenAPI document
     * @param expectedParams parameters listed for a contract operation
     * @param generated running service's OpenAPI document
     * @param actualParams parameters listed for the generated operation
     */
    private static void assertParameters(JsonNode contract, JsonNode expectedParams,
                                         JsonNode generated, JsonNode actualParams) {
        assertThat(actualParams.size()).isEqualTo(expectedParams.size());
        for (JsonNode parameter : expectedParams) {
            JsonNode expected = resolve(contract, parameter);
            String name = expected.path("name").asText();
            JsonNode actual = null;
            for (JsonNode entry : actualParams) {
                JsonNode candidate = resolve(generated, entry);
                if (candidate.path("name").asText().equals(name)) {
                    actual = candidate;
                    break;
                }
            }
            assertThat(actual).as("Parameter %s", name).isNotNull();
            assertThat(actual.path("in")).as("Location of %s", name).isEqualTo(expected.path("in"));
            assertThat(actual.path("required").asBoolean()).as("Required flag of %s", name)
                    .isEqualTo(expected.path("required").asBoolean());
            assertSchema(contract, expected.path("schema"), generated, actual.path("schema"), name);
        }
    }

    /**
     * Checks that each response status provides the expected content type and body schema.
     *
     * @param contract central OpenAPI document
     * @param expectedResponses responses listed for a contract operation
     * @param generated running service's OpenAPI document
     * @param actualResponses responses listed for the generated operation
     */
    private static void assertResponses(JsonNode contract, JsonNode expectedResponses,
                                        JsonNode generated, JsonNode actualResponses) {
        assertThat(fieldNames(actualResponses)).isEqualTo(fieldNames(expectedResponses));
        for (String code : fieldNames(expectedResponses)) {
            JsonNode expected = resolve(contract, expectedResponses.path(code)).path("content");
            JsonNode actual = resolve(generated, actualResponses.path(code)).path("content");
            assertThat(fieldNames(actual)).isEqualTo(fieldNames(expected));
            for (String mediaType : fieldNames(expected)) {
                assertSchema(contract, expected.path(mediaType).path("schema"),
                        generated, actual.path(mediaType).path("schema"), code + " " + mediaType);
            }
        }
    }

    /**
     * Recursively compares the behaviorally relevant schema fields after resolving local references.
     *
     * @param contract central OpenAPI document containing expected definitions
     * @param expectedNode expected schema or schema reference
     * @param generated generated OpenAPI document containing actual definitions
     * @param actualNode actual schema or schema reference
     * @param location the parameter or response location used in assertion messages
     */
    private static void assertSchema(JsonNode contract, JsonNode expectedNode, JsonNode generated,
                                     JsonNode actualNode, String location) {
        JsonNode expected = resolve(contract, expectedNode);
        JsonNode actual = resolve(generated, actualNode);
        assertThat(actual.isObject()).as("Schema at %s", location).isTrue();
        for (String keyword : SCHEMA_KEYWORDS) {
            assertThat(actual.path(keyword).asText()).as("%s at %s", keyword, location)
                    .isEqualTo(expected.path(keyword).asText());
        }
        assertThat(actual.path("enum")).as("Allowed values at %s", location).isEqualTo(expected.path("enum"));
        assertThat(actual.path("nullable").asBoolean()).as("Nullability at %s", location)
                .isEqualTo(expected.path("nullable").asBoolean());
        assertThat(textValues(actual.path("required"))).as("Required properties at %s", location)
                .isEqualTo(textValues(expected.path("required")));
        JsonNode expectedProperties = expected.path("properties");
        JsonNode actualProperties = actual.path("properties");
        assertThat(fieldNames(actualProperties)).as("Properties at %s", location).isEqualTo(fieldNames(expectedProperties));
        for (String name : fieldNames(expectedProperties)) {
            assertSchema(contract, expectedProperties.path(name), generated, actualProperties.path(name), location + "." + name);
        }
        if (expected.has("items")) {
            assertSchema(contract, expected.path("items"), generated, actual.path("items"), location + "[]");
        }
    }

    /**
     * Resolves a local reference within a document, or returns an inline value unchanged.
     *
     * @param document the corresponding OpenAPI document
     * @param value inline value or internal reference
     * @return the referenced definition or the inline value
     */
    private static JsonNode resolve(JsonNode document, JsonNode value) {
        return value.has("$ref") ? document.at(value.path("$ref").asText().substring(1)) : value;
    }

    /**
     * Names the entries in an OpenAPI object without depending on their display order.
     *
     * @param object an object or an absent optional entry
     * @return its field names, empty for an absent object
     */
    private static Set<String> fieldNames(JsonNode object) {
        Set<String> names = new HashSet<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    /**
     * Reads the strings in an OpenAPI array without depending on their display order.
     *
     * @param array an array of strings or an absent optional entry
     * @return its strings, empty for an absent array
     */
    private static Set<String> textValues(JsonNode array) {
        Set<String> values = new HashSet<>();
        array.forEach(element -> values.add(element.asText()));
        return values;
    }
}
