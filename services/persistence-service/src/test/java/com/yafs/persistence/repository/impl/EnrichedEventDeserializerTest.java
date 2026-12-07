package com.yafs.persistence.repository.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.confluent.kafka.schemaregistry.client.rest.exceptions.RestClientException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.io.Encoder;
import org.apache.avro.io.EncoderFactory;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import yafs.events.EnrichedTransaction;

/** Verifies the failure classifications across the real Confluent registry client and deserializer. */
class EnrichedEventDeserializerTest {
    /**
     * Routes only a confirmed unknown schema ID to the DLQ and preserves all other registry failures.
     *
     * @param status HTTP response status
     * @param errorCode Schema Registry error code from the response body
     * @param invalid whether this response proves that the input cannot be decoded
     * @throws IOException if the local test registry could not be opened
     */
    @ParameterizedTest
    @CsvSource({"404, 40403, true", "404, 404, false", "401, 401, false", "429, 429, false", "503, 50301, false"})
    void distinguishesUnknownIdFromOtherRegistryFailures(int status, int errorCode, boolean invalid) throws IOException {
        var registry = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        registry.createContext("/schemas/ids/20", exchange -> {
            byte[] body = ("{\"error_code\":" + errorCode + ",\"message\":\"Test error\"}")
                    .getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/vnd.schemaregistry.v1+json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        registry.start();
        String url = "http://127.0.0.1:" + registry.getAddress().getPort();
        try (var deserializer = new EnrichedEventDeserializer(url, Map.of("schema.registry.url", url))) {
            byte[] payload = ByteBuffer.allocate(6).put((byte) 0).putInt(20).put((byte) 2).array();
            assertThatThrownBy(() -> deserializer.read("input", new RecordHeaders(), payload))
                    .satisfies(failure -> {
                        if (invalid) {
                            assertThat(failure).isInstanceOfSatisfying(InvalidEnrichedRecord.class,
                                    rejected -> assertThat(rejected.reason())
                                            .isEqualTo(InvalidEnrichedRecord.Reason.INVALID_AVRO));
                        } else {
                            assertThat(failure).isInstanceOf(IllegalStateException.class);
                            assertThat(failure.getCause()).isInstanceOfSatisfying(RestClientException.class,
                                    registryFailure -> assertThat(registryFailure.getStatus()).isEqualTo(status));
                        }
                    });
        } finally {
            registry.stop(0);
        }
    }

    /**
     * Accepts both Avro boolean values and classifies an invalid boolean byte as invalid Avro.
     *
     * @param wireValue raw byte to write for isRecurring
     * @throws IOException if fixture encoding or starting the local registry fails
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void requiresAnAvroBooleanByte(int wireValue) throws IOException {
        Schema schema = EnrichedTransaction.getClassSchema();
        var mapper = new ObjectMapper();
        byte[] response = mapper.writeValueAsBytes(mapper.createObjectNode().put("schema", schema.toString()));
        var registry = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        registry.createContext("/schemas/ids/20", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/vnd.schemaregistry.v1+json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        registry.start();
        String url = "http://127.0.0.1:" + registry.getAddress().getPort();
        try (var deserializer = new EnrichedEventDeserializer(url, Map.of("schema.registry.url", url))) {
            byte[] payload = withBooleanByte(schema, wireValue);
            if (wireValue > 1) {
                assertThatThrownBy(() -> deserializer.read("input", new RecordHeaders(), payload))
                        .isInstanceOfSatisfying(InvalidEnrichedRecord.class, rejected ->
                                assertThat(rejected.reason()).isEqualTo(InvalidEnrichedRecord.Reason.INVALID_AVRO));
            } else {
                assertThat(deserializer.read("input", new RecordHeaders(), payload).getIsRecurring())
                        .isEqualTo(wireValue == 1);
            }
        } finally {
            registry.stop(0);
        }
    }

    /**
     * Encodes a synthetic EnrichedTransaction, supplying the isRecurring field as a raw Avro byte.
     *
     * @param schema writer schema advertised by the test registry
     * @param wireValue byte emitted for the boolean field
     * @return the Kafka value, including the Confluent header
     * @throws IOException if Avro cannot encode the fixture
     */
    private static byte[] withBooleanByte(Schema schema, int wireValue) throws IOException {
        var record = new GenericData.Record(schema);
        record.put("transactionId", "a".repeat(64));
        record.put("userId", "test-user");
        record.put("accountIban", "DE02120300000000202051");
        record.put("bookingDate", "2026-09-10");
        record.put("amount", "14.50");
        record.put("currency", "EUR");
        record.put("merchantNormalized", "market");
        record.put("category", "food");
        record.put("isRecurring", false);
        var writer = new GenericDatumWriter<GenericData.Record>(schema) {
            /**
             * Supplies the test byte at the correct field while leaving other field encodings to Avro.
             */
            @Override
            protected void writeField(Object datum, Schema.Field field, Encoder out, Object state) throws IOException {
                if ("isRecurring".equals(field.name())) {
                    out.writeFixed(new byte[]{(byte) wireValue});
                } else {
                    super.writeField(datum, field, out, state);
                }
            }
        };
        var bytes = new ByteArrayOutputStream();
        bytes.write(ByteBuffer.allocate(5).put((byte) 0).putInt(20).array());
        var encoder = EncoderFactory.get().directBinaryEncoder(bytes, null);
        writer.write(record, encoder);
        encoder.flush();
        return bytes.toByteArray();
    }
}
