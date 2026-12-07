package com.yafs.persistence.repository.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.yafs.persistence.config.PersistenceKafkaConfiguration;
import com.yafs.persistence.repository.TransactionRepository;
import com.yafs.persistence.testsupport.KafkaTestContainers;
import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaAdmin;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import yafs.events.DeadLetterRecord;
import yafs.events.EnrichedTransaction;

/** Verifies offset recovery against Kafka and Confluent Schema Registry. */
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class PersistenceKafkaRecoveryTest {
    private static final String INPUT = "enriched-transactions";
    private static final String DEAD_LETTER = "enriched-transactions-persistence-dlq";
    private static final String GROUP = "persistence-recovery-test";
    private static final TopicPartition POSITION = new TopicPartition(INPUT, 0);
    private static final int MIB = 1024 * 1024;
    private static final String HASH = "a".repeat(64);
    private static final byte[] KEY = HASH.getBytes(StandardCharsets.UTF_8);
    private static final Network NETWORK = Network.newNetwork();

    @Container
    private static final KafkaContainer KAFKA = KafkaTestContainers.kafka(NETWORK);

    @Container
    private static final GenericContainer<?> REGISTRY = KafkaTestContainers.schemaRegistry(NETWORK, KAFKA);

    /**
     * Holds the offset through a registry outage and failed dead-letter send, then resumes from the committed
     * position after restarting the listener.
     *
     * @param output application logs used to observe the failed broker send
     * @throws Exception if a test client operation fails or times out
     */
    @Test
    void retriesRegistryAndDeadLetterFailuresAndResumesFromCommittedOffset(CapturedOutput output) throws Exception {
        String registryUrl = "http://" + REGISTRY.getHost() + ":" + REGISTRY.getMappedPort(8081);
        var registryAvailable = new AtomicBoolean(false);
        var blockedRequests = new AtomicInteger();
        var proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        proxy.createContext("/", exchange -> relay(exchange, http, registryUrl, registryAvailable, blockedRequests));
        proxy.start();
        String proxyUrl = "http://127.0.0.1:" + proxy.getAddress().getPort();

        try (Admin admin = Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()));
             var serializer = new KafkaAvroSerializer();
             var producer = new KafkaProducer<byte[], byte[]>(Map.of("bootstrap.servers", KAFKA.getBootstrapServers(),
                     "key.serializer", ByteArraySerializer.class, "value.serializer", ByteArraySerializer.class,
                     "max.request.size", 2 * MIB))) {
            createTopic(admin, new NewTopic(INPUT, 1, (short) 1));
            serializer.configure(Map.of("schema.registry.url", registryUrl), false);
            byte[] legacy = serializer.serialize(INPUT, event(null,
                    List.of("userId", "accountIban", "classificationConfigVersion", "classificationRuleId")));
            byte[] valid = serializer.serialize(INPUT, event("test-user",
                    List.of("classificationConfigVersion", "classificationRuleId")));
            byte[] noncanonical = serializer.serialize(INPUT, event(" test-user ", List.of()));
            producer.send(new ProducerRecord<>(INPUT, KEY, valid)).get(10, TimeUnit.SECONDS);

            var firstRepository = mock(TransactionRepository.class);
            try (var app = start(proxyUrl, firstRepository)) {
                await().atMost(Duration.ofSeconds(25)).until(() -> blockedRequests.get() >= 2);
                assertThat(committedOffset(admin)).isNull();

                registryAvailable.set(true);
                awaitOffset(admin, 1);
                verify(firstRepository).insertIfAbsent(argThat(transaction ->
                        transaction.key().userId().equals("test-user") && transaction.classificationConfigVersion() == null
                                && transaction.classificationRuleId() == null));

                sendInvalidRecord(producer, legacy);
                await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                        assertThat(output.getAll()).contains("Topic " + DEAD_LETTER + " not present in metadata"));
                assertThat(committedOffset(admin)).isEqualTo(1L);

                // Re-enable provisioning at the recovery point, using the service's actual topic declaration.
                assertThat(app.getBean(KafkaAdmin.class).initialize()).isTrue();
                awaitOffset(admin, 2);
                assertDeadLetter(registryUrl, legacy, 0, 1, "MISSING_BOOKING_CONTEXT", KEY, traceHeaders());

                sendInvalidRecord(producer, noncanonical);
                awaitOffset(admin, 3);
                assertDeadLetter(registryUrl, noncanonical, 1, 2, "INVALID_TRANSACTION", KEY, traceHeaders());

                byte[] malformed = new byte[MIB - 116];
                malformed[0] = 7; // Invalid Confluent magic byte.
                producer.send(new ProducerRecord<>(INPUT, 0, null, malformed)).get(10, TimeUnit.SECONDS);
                awaitOffset(admin, 4);
                int wrapperSize = assertDeadLetter(registryUrl, malformed, 2, 3, "INVALID_AVRO", null, List.of());
                assertThat(wrapperSize).isGreaterThan(MIB);
                verify(firstRepository, times(1)).insertIfAbsent(any());
            }

            producer.send(new ProducerRecord<>(INPUT, KEY, valid)).get(10, TimeUnit.SECONDS);
            var nextRepository = mock(TransactionRepository.class);
            try (var app = start(proxyUrl, nextRepository)) {
                awaitOffset(admin, 5);
                verify(nextRepository, times(1)).insertIfAbsent(any());
            }
        } finally {
            proxy.stop(0);
        }
    }

    /**
     * Forwards registry requests unless the test simulates a service outage.
     *
     * @param exchange registry request from the application
     * @param http client that forwards to the running registry
     * @param url actual registry base URL
     * @param available flag indicating whether to forward requests
     * @param blockedRequests counter of requests suppressed by the simulated outage
     * @throws IOException if the registry request or response fails
     */
    private static void relay(HttpExchange exchange, HttpClient http, String url, AtomicBoolean available,
            AtomicInteger blockedRequests) throws IOException {
        try (exchange) {
            if (!available.get()) {
                blockedRequests.incrementAndGet();
                byte[] error = "{\"error_code\":50301,\"message\":\"Service unavailable\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/vnd.schemaregistry.v1+json");
                exchange.sendResponseHeaders(503, error.length);
                exchange.getResponseBody().write(error);
                return;
            }

            byte[] body = exchange.getRequestBody().readAllBytes();
            var request = HttpRequest.newBuilder(URI.create(url + exchange.getRequestURI()))
                    .method(exchange.getRequestMethod(), HttpRequest.BodyPublishers.ofByteArray(body))
                    .header("Content-Type", "application/vnd.schemaregistry.v1+json")
                    .timeout(Duration.ofSeconds(5)).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            response.headers().firstValue("Content-Type").ifPresent(type ->
                    exchange.getResponseHeaders().set("Content-Type", type));
            exchange.sendResponseHeaders(response.statusCode(), response.body().length);
            exchange.getResponseBody().write(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Starts the actual listener configuration with a supplied repository test double.
     *
     * @param registryUrl test-facing registry endpoint
     * @param repository port used by the listener for successful storage and duplicates
     * @return the application context to close when simulating restart
     */
    private static ConfigurableApplicationContext start(String registryUrl, TransactionRepository repository) {
        return new SpringApplicationBuilder(KafkaTestApplication.class).web(WebApplicationType.NONE)
                .initializers(context -> context.getBeanFactory().registerSingleton("transactionRepository", repository))
                .run("--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                        "--yafs.persistence.kafka.schema-registry-url=" + registryUrl,
                        "--yafs.persistence.kafka.consumer-group=" + GROUP,
                        "--spring.kafka.producer.properties[max.block.ms]=1200", "--spring.kafka.admin.auto-create=false");
    }

    /**
     * Constructs a transaction event from the current or a legacy writer schema.
     *
     * @param userId user ID carried when the writer schema has the context fields
     * @param omittedFields fields to leave out of the writer schema to simulate older producers
     * @return a synthetic transaction in the selected schema
     */
    private static GenericData.Record event(String userId, List<String> omittedFields) {
        Schema current = EnrichedTransaction.getClassSchema();
        Schema writer = current;
        if (!omittedFields.isEmpty()) {
            var fields = current.getFields().stream().filter(field -> !omittedFields.contains(field.name()))
                    .map(field -> new Schema.Field(field, field.schema())).toList();
            writer = Schema.createRecord(current.getName(), null, current.getNamespace(), false, fields);
        }
        var record = new GenericData.Record(writer);
        record.put("transactionId", HASH);
        if (writer.getField("userId") != null) {
            record.put("userId", userId);
            record.put("accountIban", "DE02120300000000202051");
        }
        record.put("bookingDate", "2026-09-10");
        record.put("amount", "-14.50");
        record.put("currency", "EUR");
        record.put("merchantNormalized", "market");
        record.put("category", "food");
        record.put("isRecurring", false);
        return record;
    }

    /**
     * Sends an invalid fixture with ordered duplicate headers so the DLQ can verify both values.
     *
     * @param producer client that sends the original record
     * @param payload binary Avro fixture
     * @throws Exception if publishing the record fails or times out
     */
    private static void sendInvalidRecord(KafkaProducer<byte[], byte[]> producer, byte[] payload) throws Exception {
        var record = new ProducerRecord<>(INPUT, 0, KEY, payload,
                traceHeaders());
        producer.send(record).get(10, TimeUnit.SECONDS);
    }

    /** @return original headers used to exercise duplicate names, ordering, and null preservation */
    private static List<Header> traceHeaders() {
        return List.of(new RecordHeader("trace", new byte[]{42}), new RecordHeader("trace", null));
    }

    /**
     * Creates a single-partition topic at a known position.
     *
     * @param admin Kafka administration client
     * @param topic test topic declaration
     * @throws Exception if creating the topic fails or times out
     */
    private static void createTopic(Admin admin, NewTopic topic) throws Exception {
        admin.createTopics(List.of(topic)).all().get(10, TimeUnit.SECONDS);
    }

    /**
     * Looks up the next confirmed offset for the source partition.
     *
     * @param admin Kafka administration client
     * @return confirmed offset or null before the first acknowledgment
     * @throws Exception if the group lookup fails or times out
     */
    private static Long committedOffset(Admin admin) throws Exception {
        var offsets = admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata()
                .get(5, TimeUnit.SECONDS);
        var metadata = offsets.get(POSITION);
        return metadata == null ? null : metadata.offset();
    }

    /**
     * Waits for the consumer group to commit an expected offset.
     *
     * @param admin Kafka administration client
     * @param expected next offset for the source partition
     */
    private static void awaitOffset(Admin admin, long expected) {
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() ->
                assertThat(committedOffset(admin)).isEqualTo(expected));
    }

    /**
     * Verifies the confirmed dead letter and byte-for-byte preservation of its source record.
     *
     * @param registryUrl direct Schema Registry URL for the test client
     * @param invalid original serialized transaction
     * @param dlqOffset expected offset of the published dead letter
     * @param sourceOffset expected offset of the original record
     * @param errorCode expected reason for rejecting the original record
     * @param inputKey original byte key or null
     * @param inputHeaders headers carried by the original record
     * @return total serialized key and value size of the published dead letter
     */
    private static int assertDeadLetter(String registryUrl, byte[] invalid, long dlqOffset,
            long sourceOffset, String errorCode, byte[] inputKey, List<Header> inputHeaders) {
        try (var consumer = new KafkaConsumer<String, DeadLetterRecord>(Map.of(
                "bootstrap.servers", KAFKA.getBootstrapServers(),
                "key.deserializer", StringDeserializer.class,
                "value.deserializer", KafkaAvroDeserializer.class,
                "specific.avro.reader", true,
                "schema.registry.url", registryUrl,
                "enable.auto.commit", false))) {
            var partition = new TopicPartition(DEAD_LETTER, 0);
            consumer.assign(List.of(partition));
            consumer.seek(partition, dlqOffset);
            var records = consumer.poll(Duration.ofSeconds(5));
            assertThat(records).hasSize(1);
            var record = records.iterator().next();
            assertThat(record.key()).isEqualTo(INPUT + ":0:" + sourceOffset);
            var deadLetter = record.value();
            assertThat(deadLetter.getConsumerGroup()).isEqualTo(GROUP);
            assertThat(deadLetter.getError().getCode()).isEqualTo(errorCode);
            assertThat(deadLetter.getSource().getTopic()).isEqualTo(INPUT);
            assertThat(deadLetter.getSource().getPartition()).isZero();
            assertThat(deadLetter.getSource().getOffset()).isEqualTo(sourceOffset);
            assertThat(deadLetter.getOriginal().getKey()).isEqualTo(inputKey == null ? null : ByteBuffer.wrap(inputKey));
            assertThat(deadLetter.getOriginal().getPayload()).isEqualTo(ByteBuffer.wrap(invalid));
            var headers = deadLetter.getOriginal().getHeaders();
            assertThat(headers).hasSameSizeAs(inputHeaders);
            for (int i = 0; i < headers.size(); i++) {
                Header original = inputHeaders.get(i);
                assertThat(headers.get(i).getName()).isEqualTo(original.key());
                byte[] originalValue = original.value();
                assertThat(headers.get(i).getValue())
                        .isEqualTo(originalValue == null ? null : ByteBuffer.wrap(originalValue));
            }
            return record.serializedKeySize() + record.serializedValueSize();
        }
    }

    /** Runs the service's Kafka configuration without the separate PostgreSQL and HTTP adapters. */
    @EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class})
    @Import(PersistenceKafkaConfiguration.class)
    static class KafkaTestApplication {
    }
}
