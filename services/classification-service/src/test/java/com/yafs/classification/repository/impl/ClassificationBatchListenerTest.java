package com.yafs.classification.repository.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.yafs.classification.domain.impl.TransactionClassifierImpl;
import com.yafs.classification.domain.impl.RuleSetCompilerImpl;
import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.model.ClassificationConfig.Rule;
import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.repository.KafkaRecordProducer;
import com.yafs.classification.repository.TransactionEventCodec;
import io.confluent.kafka.schemaregistry.ParsedSchema;
import io.confluent.kafka.schemaregistry.client.MockSchemaRegistryClient;
import io.confluent.kafka.schemaregistry.client.rest.RestService;
import io.confluent.kafka.schemaregistry.client.rest.entities.SchemaString;
import io.confluent.kafka.schemaregistry.client.rest.exceptions.RestClientException;
import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import yafs.events.DeadLetterRecord;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

/**
 * Exercises the Kafka adapter's snapshot handling, Avro compatibility, dead-letter mapping, and failure
 * propagation.
 */
class ClassificationBatchListenerTest {
    private static final String RAW = "raw-transactions";
    private static final String ENRICHED = "enriched-transactions";
    private static final String DLQ = "raw-transactions-classification-dlq";
    private static final String GROUP = "yafs-classification";
    private static final Map<String, String> REGISTRY_CONFIG = Map.of(
            "schema.registry.url", "mock://classification-test", "specific.avro.reader", "true");
    private static final TopicPartition PARTITION = new TopicPartition(RAW, 1);
    private static final String ID = "0123456789abcdef".repeat(4);
    private static final byte[] KEY = ID.getBytes(StandardCharsets.UTF_8);
    private static final byte[] BAD_AVRO = {1, 4, 7};

    private final MockSchemaRegistryClient registry = new MockSchemaRegistryClient();
    private final KafkaAvroSerializer serializer = new KafkaAvroSerializer(registry, REGISTRY_CONFIG);
    private final KafkaAvroDeserializer deserializer = new KafkaAvroDeserializer(registry, REGISTRY_CONFIG);
    private final PreparedRuleSet initial = ruleSet("groceries");
    private final InMemoryRuleSetStore store = new InMemoryRuleSetStore(initial);
    private final TransactionClassifierImpl transactionClassifier = new TransactionClassifierImpl(store);
    private final TransactionEventCodec codec = new RegisteredAvro(registry, serializer);

    /** Closes the Avro serializers used by the test. */
    @AfterEach
    void closeClients() {
        deserializer.close();
        serializer.close();
    }

    /**
     * Changes the active configuration between records and checks that the next booking uses the new
     * version.
     */
    @Test
    void usesNewSnapshotForTheNextRecordInTheBatch() {
        RawTransaction original = raw();
        byte[] value = serializer.serialize(RAW, original);
        var records = batch(record(14, KEY, value), record(15, KEY, value));
        PreparedRuleSet replacement = ruleSet("shopping");
        List<EnrichedTransaction> enriched = new ArrayList<>();

        process(records, codec, (topic, key, payload) -> {
            assertThat(key).containsExactly(KEY);
            assertThat(topic).isEqualTo(ENRICHED);
            enriched.add((EnrichedTransaction) deserializer.deserialize(topic, payload));
            if (enriched.size() == 1) {
                assertThat(store.replace(initial.version(), replacement)).isTrue();
            }
        });

        assertThat(enriched).extracting(EnrichedTransaction::getClassificationConfigVersion)
                .containsExactly(initial.version(), replacement.version());
        assertThat(enriched).extracting(EnrichedTransaction::getCategory).containsExactly("groceries", "shopping");
        assertThat(enriched).allSatisfy(output -> {
            assertThat(output.getTransactionId()).isEqualTo(original.getTransactionId());
            assertThat(output.getUserId()).isEqualTo(original.getUserId());
            assertThat(output.getAccountIban()).isEqualTo(original.getAccountIban());
            assertThat(output.getBookingDate()).isEqualTo(original.getBookingDate());
            assertThat(output.getAmount()).isEqualTo(original.getAmount());
            assertThat(output.getCurrency()).isEqualTo(original.getCurrency());
            assertThat(output.getCounterpartyName()).isEqualTo(original.getCounterpartyName());
            assertThat(output.getPurpose()).isEqualTo(original.getPurpose());
            assertThat(output.getMerchantNormalized()).isEqualTo("supermarket");
            assertThat(output.getClassificationRuleId()).isEqualTo("shop");
            assertThat(output.getIsRecurring()).isFalse();
        });
    }

    /**
     * Changes the active configuration during decoding and verifies that the in-progress record retains
     * its starting version.
     */
    @Test
    void retainsTheSnapshotWhenConfigurationChangesDuringRegistryLookup() {
        PreparedRuleSet replacement = ruleSet("shopping");
        byte[] value = serializer.serialize(RAW, raw());
        var changingRegistry = new MockSchemaRegistryClient() {
            private boolean changed;

            /**
             * Replaces the active rule snapshot on the first schema lookup before returning the writer
             * schema.
             */
            @Override
            public ParsedSchema getSchemaById(int id) throws IOException, RestClientException {
                if (!changed) {
                    assertThat(store.replace(initial.version(), replacement)).isTrue();
                    changed = true;
                }
                return registry.getSchemaById(id);
            }
        };
        var changingCodec = new RegisteredAvro(changingRegistry, serializer);
        var outputVersions = new ArrayList<String>();

        process(batch(record(14, KEY, value), record(15, KEY, value)),
                changingCodec, (topic, key, payload) -> outputVersions.add(
                        ((EnrichedTransaction) deserializer.deserialize(topic, payload))
                                .getClassificationConfigVersion()));

        assertThat(outputVersions).containsExactly(initial.version(), replacement.version());
    }

    /**
     * Checks preservation of Kafka metadata and bytes for rejected records while a following valid booking
     * is still classified.
     */
    @Test
    void preservesOriginalBytesAndHeadersForDlqAndContinuesWithTheNextBooking() {
        byte[] invalidKey = {3, 0, (byte) 0xf0};
        var malformed = record(3, invalidKey, BAD_AVRO);
        malformed.headers().add("duplicate", null).add("duplicate", new byte[] {11, 0});
        var tombstone = record(4, null, null);
        byte[] value = serializer.serialize(RAW, RawTransaction.newBuilder(raw())
                .setCounterpartyName(null).setPurpose(null).build());
        List<Object> outputs = new ArrayList<>();

        process(batch(malformed, tombstone, record(5, KEY, value)),
                codec, (topic, key, payload) -> outputs.add(deserializer.deserialize(topic, payload)));

        var first = (DeadLetterRecord) outputs.get(0);
        assertThat(first.getSource().getTopic()).isEqualTo(RAW);
        assertThat(first.getSource().getPartition()).isEqualTo(PARTITION.partition());
        assertThat(first.getSource().getOffset()).isEqualTo(3);
        assertThat(first.getConsumerGroup()).isEqualTo(GROUP);
        assertThat(first.getError().getCode()).isEqualTo("INVALID_AVRO");
        assertThat(first.getOriginal().getKey()).isEqualTo(ByteBuffer.wrap(invalidKey));
        assertThat(first.getOriginal().getPayload()).isEqualTo(ByteBuffer.wrap(BAD_AVRO));
        assertThat(first.getOriginal().getHeaders()).satisfiesExactly(
                header -> {
                    assertThat(header.getName()).isEqualTo("duplicate");
                    assertThat(header.getValue()).isNull();
                },
                header -> {
                    assertThat(header.getName()).isEqualTo("duplicate");
                    assertThat(header.getValue()).isEqualTo(ByteBuffer.wrap(new byte[] {11, 0}));
                });
        var second = (DeadLetterRecord) outputs.get(1);
        assertThat(second.getOriginal().getKey()).isNull();
        assertThat(second.getOriginal().getPayload()).isNull();
        var fallback = (EnrichedTransaction) outputs.get(2);
        assertThat(fallback.getCategory()).isEqualTo("uncategorized");
        assertThat(fallback.getMerchantNormalized()).isEmpty();
        assertThat(fallback.getClassificationRuleId()).isNull();
    }

    /** Verifies that registry IDs for other serialization formats are treated as invalid input. */
    @Test
    void routesNonAvroRegistrySchemaIdsToDlqAndContinuesWithTheNextBooking() throws IOException {
        byte[] valid = serializer.serialize(RAW, raw());
        int avroId = ByteBuffer.wrap(valid, 1, Integer.BYTES).getInt();
        int jsonId = avroId + 1;
        int protobufId = avroId + 2;
        List<Integer> lookedUp = new ArrayList<>();
        var rest = new RestService("http://unused") {
            /** Records schema lookups and supplies representative Avro and non-Avro registry responses. */
            @Override
            public SchemaString getId(int id, String subject) {
                lookedUp.add(id);
                if (id == avroId) {
                    return new SchemaString(RawTransaction.getClassSchema().toString());
                }
                var stored = new SchemaString("irrelevant non-Avro schema");
                stored.setSchemaType(id == jsonId ? "JSON" : "PROTOBUF");
                return stored;
            }
        };
        try (var registry = new RawSchemaRegistry(rest)) {
            var codec = new RegisteredAvro(registry, serializer);
            byte[] json = ByteBuffer.allocate(6).put((byte) 0).putInt(jsonId).put((byte) 1).array();
            byte[] protobuf = ByteBuffer.allocate(6).put((byte) 0).putInt(protobufId).put((byte) 1).array();
            var records = batch(record(1, KEY, json), record(2, KEY, protobuf), record(3, KEY, valid));
            List<Object> outputs = new ArrayList<>();

            process(records, codec,
                    (topic, key, payload) -> outputs.add(deserializer.deserialize(topic, payload)));

            assertInvalidAvro(outputs.get(0), json);
            assertInvalidAvro(outputs.get(1), protobuf);
            assertThat(outputs.get(2)).isInstanceOf(EnrichedTransaction.class);
            assertThat(lookedUp).containsExactly(jsonId, protobufId, avroId);
        }
    }

    /** Verifies that malformed UTF-8 is preserved for diagnosis and valid Unicode is decoded correctly. */
    @Test
    void preservesMalformedUtf8InDlqAndReadsValidUnicodeInTheNextBooking() {
        byte[] malformed = serializer.serialize(RAW, RawTransaction.newBuilder(raw())
                .setCounterpartyName("x").setPurpose(null).build());
        int merchantByte = malformed.length - 2;
        assertThat(malformed[merchantByte]).isEqualTo((byte) 'x');
        malformed[merchantByte] = (byte) 0xFF;
        byte[] valid = serializer.serialize(RAW, RawTransaction.newBuilder(raw())
                .setCounterpartyName("Müller").build());
        var records = batch(record(1, KEY, malformed), record(2, KEY, valid));
        List<Object> outputs = new ArrayList<>();

        process(records, codec,
                (topic, key, payload) -> outputs.add(deserializer.deserialize(topic, payload)));

        assertInvalidAvro(outputs.get(0), malformed);
        assertThat(((EnrichedTransaction) outputs.get(1)).getCounterpartyName()).isEqualTo("Müller");
    }

    /** Checks field validation and verifies that a later valid booking remains processable. */
    @Test
    void routesInvalidBookingFieldsToDlqAndContinuesWithTheNextBooking() {
        List<RawTransaction> bookings = List.of(
                RawTransaction.newBuilder(raw()).setAccountIban("x").build(),
                RawTransaction.newBuilder(raw()).setAccountIban("DE0212030000000020205").build(),
                RawTransaction.newBuilder(raw()).setBookingDate("+10000-01-01").build(),
                RawTransaction.newBuilder(raw()).setBookingDate("2026-02-29").build(),
                RawTransaction.newBuilder(raw()).setAmount("1E3").build(),
                RawTransaction.newBuilder(raw()).setAccountIban(" ").build(),
                RawTransaction.newBuilder(raw()).setAmount("+0.00").build());
        List<ConsumerRecord<byte[], byte[]>> records = new ArrayList<>();
        for (RawTransaction booking : bookings) {
            records.add(record(records.size(), KEY, serializer.serialize(RAW, booking)));
        }
        var batch = new ConsumerRecords<>(Map.of(PARTITION, records));
        List<String> reasons = new ArrayList<>();
        List<EnrichedTransaction> enriched = new ArrayList<>();

        process(batch, codec, (topic, key, payload) -> {
            if (topic.equals(DLQ)) {
                var dead = (DeadLetterRecord) deserializer.deserialize(topic, payload);
                assertThat(dead.getSource().getOffset()).isEqualTo(reasons.size());
                assertThat(dead.getOriginal().getPayload()).isEqualTo(ByteBuffer.wrap(records.get(reasons.size()).value()));
                reasons.add(dead.getError().getCode());
            } else {
                assertThat(topic).isEqualTo(ENRICHED);
                enriched.add((EnrichedTransaction) deserializer.deserialize(topic, payload));
            }
        });

        assertThat(reasons).containsExactly("INVALID_TRANSACTION", "INVALID_TRANSACTION", "INVALID_TRANSACTION",
                "INVALID_TRANSACTION", "INVALID_TRANSACTION", "MISSING_BOOKING_CONTEXT");
        assertThat(enriched).extracting(EnrichedTransaction::getAmount).containsExactly("+0.00");
    }

    /**
     * Verifies that a legacy schema can be read and that missing booking context still produces a
     * dead-letter record.
     */
    @Test
    void readsLegacyAliasesAndRoutesMissingContextToDlq() {
        Schema schema = new Schema.Parser().parse("""
                {"type":"record","name":"RawTransaction","namespace":"yafs.events","fields":[
                {"name":"transactionId","type":"string"},
                {"name":"timestamp","type":"string"},
                {"name":"amount","type":"string"},
                {"name":"merchant","type":["null","string"],"default":null},
                {"name":"description","type":["null","string"],"default":null}
                ]}
                """);
        var legacy = new GenericData.Record(schema);
        legacy.put("transactionId", ID);
        legacy.put("timestamp", "2026-11-30");
        legacy.put("amount", "-15.01");
        legacy.put("merchant", "Supermarket");
        byte[] value = serializer.serialize(RAW, legacy);

        process(batch(record(8, KEY, value)), codec,
                (topic, key, payload) -> {
                    assertThat(topic).isEqualTo(DLQ);
                    var dead = (DeadLetterRecord) deserializer.deserialize(topic, payload);
                    assertThat(dead.getError().getCode()).isEqualTo("MISSING_BOOKING_CONTEXT");
                    assertThat(dead.getOriginal().getPayload()).isEqualTo(ByteBuffer.wrap(value));
                });

    }

    /**
     * Forces a send failure on either output topic and checks that the listener propagates it to its
     * caller.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void propagatesFailureWhenAnOutputFails(boolean failDlq) {
        byte[] value = serializer.serialize(RAW, raw());
        var records = batch(record(10, KEY, value), record(11, KEY, value),
                record(12, KEY, failDlq ? BAD_AVRO : value));
        List<String> published = new ArrayList<>();
        String failingTopic = failDlq ? DLQ : ENRICHED;

        assertThatThrownBy(() -> process(records, codec,
                (topic, key, payload) -> {
                    if (published.size() == 2) {
                        assertThat(topic).isEqualTo(failingTopic);
                        throw new IllegalStateException("private failure detail");
                    }
                    published.add(topic);
                }))
                .isInstanceOf(KafkaProcessingFailure.class)
                .hasMessageContaining("Publishing to " + failingTopic)
                .hasMessageContaining("offset 12")
                .hasMessageNotContaining("private failure detail")
                .hasNoCause();

        assertThat(published).containsExactly(ENRICHED, ENRICHED);
    }

    /** Verifies bounded schema registry retries and failure propagation during a transport outage. */
    @Test
    void retriesRegistryTransportErrorsAndDoesNotTreatAnOutageAsInvalidInput() {
        /** Simulates a schema registry transport outage and counts lookup attempts. */
        class OfflineRegistry extends MockSchemaRegistryClient {
            private int attempts;

            /** Records the lookup attempt and throws a transport error. */
            @Override
            public ParsedSchema getSchemaById(int id) throws IOException, RestClientException {
                attempts++;
                throw new IOException("Registry unavailable");
            }
        }
        var offline = new OfflineRegistry();
        var offlineCodec = new RegisteredAvro(offline, serializer);
        var records = batch(record(30, KEY, serializer.serialize(RAW, raw())));

        assertThatThrownBy(() -> process(records, offlineCodec,
                (topic, key, payload) -> { throw new AssertionError("Unexpected output to " + topic); }))
                .isInstanceOf(KafkaProcessingFailure.class)
                .hasMessageContaining("offset 30")
                .hasMessageContaining("IOException");

        assertThat(offline.attempts).isEqualTo(3);
    }

    /** Runs the adapter with an injected codec and publisher so the test can inspect outputs. */
    private void process(ConsumerRecords<byte[], byte[]> records, TransactionEventCodec eventCodec,
                         KafkaRecordProducer producer) {
        new ClassificationBatchListener(transactionClassifier, eventCodec, producer, GROUP, ENRICHED, DLQ)
                .onBatch(records, () -> {});
    }

    /** Verifies the dead-letter code and original payload for invalid serialized input. */
    private static void assertInvalidAvro(Object output, byte[] original) {
        assertThat(output).isInstanceOfSatisfying(DeadLetterRecord.class, dead -> {
            assertThat(dead.getError().getCode()).isEqualTo("INVALID_AVRO");
            assertThat(dead.getOriginal().getPayload()).isEqualTo(ByteBuffer.wrap(original));
        });
    }

    /** Builds a prepared rule set that sends the synthetic booking to the supplied category. */
    private static PreparedRuleSet ruleSet(String category) {
        return new RuleSetCompilerImpl().compile(new ClassificationConfig(
                List.of(new Category("uncategorized", "Uncategorized", "active"),
                        new Category("groceries", "Groceries", "active"),
                        new Category("shopping", "Shopping", "active")),
                List.of(new Rule("shop", category, 10, "Supermarket", null, null)),
                List.of()));
    }

    /** Creates a valid synthetic RawTransaction for batch tests. */
    private static RawTransaction raw() {
        return RawTransaction.newBuilder()
                .setTransactionId(ID)
                .setUserId("synthetic-user")
                .setAccountIban("DE02120300000000202051")
                .setBookingDate("2026-11-30")
                .setAmount("-15.01")
                .setCurrency("EUR")
                .setCounterpartyName("SUPERMARKET")
                .setPurpose("Payment")
                .build();
    }

    /** Builds an input record at the supplied offset in the test partition. */
    private static ConsumerRecord<byte[], byte[]> record(long offset, byte[] key, byte[] value) {
        return new ConsumerRecord<>(RAW, PARTITION.partition(), offset, key, value);
    }

    /** Wraps the test records into a single-partition Kafka batch. */
    @SafeVarargs
    private static ConsumerRecords<byte[], byte[]> batch(ConsumerRecord<byte[], byte[]>... records) {
        return new ConsumerRecords<>(Map.of(PARTITION, List.of(records)));
    }
}
