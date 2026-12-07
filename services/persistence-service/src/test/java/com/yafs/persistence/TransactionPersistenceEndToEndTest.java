package com.yafs.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.yafs.persistence.testsupport.KafkaTestContainers;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import yafs.events.EnrichedTransaction;

/** Exercises the running service's Kafka, PostgreSQL, and HTTP adapters together. */
@SpringBootTest(classes = PersistenceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DirtiesContext
class TransactionPersistenceEndToEndTest {
    private static final String TOPIC = "enriched-transactions";
    private static final String GROUP = "persistence-end-to-end";
    private static final String API = "/api/v1/transactions";
    private static final String USER = "synthetic-user";
    private static final String ACCOUNT = "DE00000000000000000042";
    private static final String ORIGINAL_HASH = "a".repeat(64);
    private static final String FAILED_HASH = "b".repeat(64);
    private static final String INDEPENDENT_HASH = "c".repeat(64);
    private static final String RULE_CONFIG_VERSION = "d".repeat(64);
    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final Network NETWORK = Network.newNetwork();

    @Container
    private static final KafkaContainer KAFKA = KafkaTestContainers.kafka(NETWORK);

    @Container
    private static final GenericContainer<?> REGISTRY = KafkaTestContainers.schemaRegistry(NETWORK, KAFKA);

    @Container
    private static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:15-alpine");

    @Autowired
    private TestRestTemplate http;

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Points the service at disposable infrastructure and enables one consumer per partition.
     * @param properties dynamic Spring configuration
     */
    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry properties) {
        properties.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        properties.add("spring.kafka.listener.concurrency", () -> 2);
        properties.add("yafs.persistence.kafka.schema-registry-url", TransactionPersistenceEndToEndTest::registryUrl);
        properties.add("yafs.persistence.kafka.consumer-group", () -> GROUP);
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
    }

    /**
     * Reads a stored Avro transaction via HTTP and proves that a committed replay preserves its entire response.
     * A deferred database constraint then fails a transaction at commit and leaves its offset open while
     * the other Kafka partition proceeds. Removing the constraint lets the same record succeed on retry.
     * @throws Exception if a Kafka client operation fails or times out
     */
    @Test
    void storesAndReadsTransactionsWhilePreservingDuplicatesAndRetryingFailedCommits() throws Exception {
        try (var admin = Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()));
             var producer = new KafkaProducer<String, EnrichedTransaction>(Map.of(
                     "bootstrap.servers", KAFKA.getBootstrapServers(),
                     "key.serializer", StringSerializer.class,
                     "value.serializer", KafkaAvroSerializer.class,
                     "schema.registry.url", registryUrl()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 2, (short) 1)))
                    .all().get(10, TimeUnit.SECONDS);

            var original = event(ORIGINAL_HASH);
            publish(producer, 0, original);
            awaitOffset(admin, 0, 1);
            JsonNode stored = readTransaction(ORIGINAL_HASH);
            assertThat(stored.path("userId").asText()).isEqualTo(USER);
            assertThat(stored.path("accountIban").asText()).isEqualTo(ACCOUNT);
            assertThat(stored.path("transactionId").asText()).isEqualTo(ORIGINAL_HASH);
            assertThat(stored.path("bookingDate").asText()).isEqualTo("2026-05-15");
            assertThat(stored.path("amount").isTextual()).isTrue();
            assertThat(stored.path("amount").asText()).isEqualTo("-27.003");
            assertThat(stored.path("currency").asText()).isEqualTo("EUR");
            assertThat(stored.path("counterpartyName").asText()).isEqualTo("Testmarkt");
            assertThat(stored.path("purpose").asText()).isEqualTo("Testkauf");
            assertThat(stored.path("merchantNormalized").asText()).isEqualTo("testmarkt");
            assertThat(stored.path("category").asText()).isEqualTo("groceries");
            assertThat(stored.path("isRecurring").isBoolean()).isTrue();
            assertThat(stored.path("isRecurring").asBoolean()).isFalse();
            assertThat(stored.path("classificationConfigVersion").asText()).isEqualTo(RULE_CONFIG_VERSION);
            assertThat(stored.path("classificationRuleId").asText()).isEqualTo("test-market");
            assertThat(Instant.parse(stored.path("storedAt").asText())).isBeforeOrEqualTo(Instant.now());

            var rescored = EnrichedTransaction.newBuilder(original)
                    .setCategory("uncategorized")
                    .setClassificationRuleId(null)
                    .setClassificationConfigVersion("e".repeat(64))
                    .build();
            publish(producer, 0, rescored);
            awaitOffset(admin, 0, 2);
            assertThat(readTransaction(ORIGINAL_HASH)).isEqualTo(stored);
            var list = get(API + "?accountIban=" + ACCOUNT);
            assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(list.getBody()).isNotNull();
            assertThat(list.getBody().path("totalElements").asLong()).isEqualTo(1);
            assertThat(list.getBody().path("items")).containsExactly(stored);

            failCommitsForOneTransaction();
            publish(producer, 0, event(FAILED_HASH));
            await().atMost(WAIT).untilAsserted(() -> assertThat(jdbc.queryForObject(
                    "SELECT CASE WHEN is_called THEN last_value ELSE 0 END FROM rejected_booking_commits", Long.class))
                    .isGreaterThanOrEqualTo(2L));
            assertThat(committedOffset(admin, 0)).isEqualTo(2L);
            assertThat(get(API + "/" + FAILED_HASH + "?accountIban=" + ACCOUNT).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);

            publish(producer, 1, event(INDEPENDENT_HASH));
            awaitOffset(admin, 1, 1);
            assertThat(readTransaction(INDEPENDENT_HASH).path("transactionId").asText()).isEqualTo(INDEPENDENT_HASH);
            assertThat(committedOffset(admin, 0)).isEqualTo(2L);

            jdbc.execute("DROP TRIGGER reject_test_booking_commit ON bookings");
            awaitOffset(admin, 0, 3);
            assertThat(readTransaction(FAILED_HASH).path("transactionId").asText()).isEqualTo(FAILED_HASH);
        }
    }

    /**
     * Installs a deferred constraint for one transaction key. The sequence survives rollbacks so the test
     * can distinguish actual commit retries from a record the consumer has yet to process.
     */
    private void failCommitsForOneTransaction() {
        jdbc.execute("CREATE SEQUENCE rejected_booking_commits");
        jdbc.execute("""
                CREATE FUNCTION reject_test_booking_commit() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    PERFORM nextval('rejected_booking_commits');
                    RAISE EXCEPTION 'synthetic commit failure' USING ERRCODE = '40001';
                END;
                $$
                """);
        jdbc.execute("""
                CREATE CONSTRAINT TRIGGER reject_test_booking_commit AFTER INSERT ON bookings
                DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
                WHEN (NEW.transaction_id = '%s')
                EXECUTE FUNCTION reject_test_booking_commit()
                """.formatted(FAILED_HASH));
    }

    /**
     * Builds a synthetic event with original payment inputs and a full set of classification fields.
     * @param hash transaction identifier and Kafka key
     * @return the generated Avro record
     */
    private static EnrichedTransaction event(String hash) {
        return EnrichedTransaction.newBuilder()
                .setUserId(USER).setAccountIban(ACCOUNT).setTransactionId(hash)
                .setBookingDate("2026-05-15").setAmount("-27.003").setCurrency("EUR")
                .setCounterpartyName("Testmarkt").setPurpose("Testkauf")
                .setMerchantNormalized("testmarkt").setCategory("groceries").setIsRecurring(false)
                .setClassificationConfigVersion(RULE_CONFIG_VERSION).setClassificationRuleId("test-market")
                .build();
    }

    /**
     * Sends an Avro transaction and waits for the broker to acknowledge the send.
     * @param producer registry-backed Kafka producer
     * @param partition destination partition
     * @param transaction synthetic transaction
     * @throws Exception if serialization or publishing fails or times out
     */
    private static void publish(KafkaProducer<String, EnrichedTransaction> producer, int partition,
            EnrichedTransaction transaction) throws Exception {
        producer.send(new ProducerRecord<>(TOPIC, partition, transaction.getTransactionId().toString(), transaction))
                .get(10, TimeUnit.SECONDS);
    }

    /**
     * Reads the committed next offset for the test group.
     * @param admin Kafka administration client
     * @param partition source partition
     * @return the next committed offset, or null before the first commit
     * @throws Exception if the Kafka lookup fails or times out
     */
    private static Long committedOffset(Admin admin, int partition) throws Exception {
        var offsets = admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata()
                .get(5, TimeUnit.SECONDS);
        var position = offsets.get(new TopicPartition(TOPIC, partition));
        return position == null ? null : position.offset();
    }

    /**
     * Waits for the consumer's broker-confirmed progress on one partition.
     * @param admin Kafka administration client
     * @param partition source partition
     * @param offset expected next committed offset
     */
    private static void awaitOffset(Admin admin, int partition, long offset) {
        await().atMost(WAIT).untilAsserted(() -> assertThat(committedOffset(admin, partition)).isEqualTo(offset));
    }

    /**
     * Fetches one existing transaction through the running HTTP server.
     * @param hash transaction identifier
     * @return the JSON representation for the synthetic user and account
     */
    private JsonNode readTransaction(String hash) {
        var response = get(API + "/" + hash + "?accountIban=" + ACCOUNT);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    /**
     * Issues a GET in the synthetic user's context.
     * @param uri request path and query for the running service
     * @return HTTP status and JSON body
     */
    private ResponseEntity<JsonNode> get(String uri) {
        var headers = new HttpHeaders();
        headers.set("X-User-Id", USER);
        return http.exchange(uri, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    /**
     * Resolves the external address of the running Schema Registry.
     * @return the registry base URL for host-side clients
     */
    private static String registryUrl() {
        return "http://" + REGISTRY.getHost() + ":" + REGISTRY.getMappedPort(8081);
    }
}
