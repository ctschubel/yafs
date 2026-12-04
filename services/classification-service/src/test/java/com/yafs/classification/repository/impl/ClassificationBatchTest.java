package com.yafs.classification.repository.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.yafs.classification.domain.impl.TransactionClassifierImpl;
import com.yafs.classification.domain.impl.RuleSetCompilerImpl;
import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.model.ClassificationConfig.Rule;
import com.yafs.classification.repository.impl.InMemoryRuleSetStore;
import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import yafs.events.DeadLetterRecord;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

class ClassificationBatchTest {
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
    private final ClassificationBatch classifier =
            new ClassificationBatch(transactionClassifier, new RegisteredAvro(registry, serializer), GROUP, ENRICHED, DLQ);
    private final MockConsumer<byte[], byte[]> consumer = new MockConsumer<>(OffsetResetStrategy.EARLIEST);
    private final KafkaRecordConsumerImpl kafkaConsumer = new KafkaRecordConsumerImpl(consumer);

    @BeforeEach
    void assignPartition() {
        consumer.assign(List.of(PARTITION));
    }

    @AfterEach
    void closeClients() {
        deserializer.close();
        serializer.close();
        consumer.close(Duration.ZERO);
    }

    @Test
    void commitsTheNextOffsetOfEveryPartitionOnlyAfterTheCallbackReturns() {
        var otherPartition = new TopicPartition(RAW, 2);
        var partitions = Set.of(PARTITION, otherPartition);
        consumer.assign(partitions);
        var records = new ConsumerRecords<byte[], byte[]>(Map.of(
                PARTITION, List.of(record(4, KEY, BAD_AVRO), record(9, KEY, BAD_AVRO)),
                otherPartition, List.of(new ConsumerRecord<>(RAW, otherPartition.partition(), 20, KEY, BAD_AVRO))));

        kafkaConsumer.processAndCommit(records, polled -> {
            assertThat(polled).isSameAs(records);
            assertThat(consumer.committed(partitions, Duration.ZERO).values()).allMatch(offset -> offset == null);
        });

        assertThat(consumer.committed(partitions, Duration.ZERO))
                .containsEntry(PARTITION, new OffsetAndMetadata(10))
                .containsEntry(otherPartition, new OffsetAndMetadata(21));
    }

    @Test
    void usesNewSnapshotForTheNextRecordInTheBatchAndCommitsOnlyAfterBothOutputs() {
        RawTransaction original = raw();
        byte[] value = serializer.serialize(RAW, original);
        var records = batch(record(14, KEY, value), record(15, KEY, value));
        PreparedRuleSet replacement = ruleSet("shopping");
        List<EnrichedTransaction> enriched = new ArrayList<>();

        processAndCommit(records, classifier, (topic, key, payload) -> {
            assertThat(committedOffset()).isNull();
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
        assertThat(committedOffset().offset()).isEqualTo(16);
    }

    @Test
    void retainsTheSnapshotWhenConfigurationChangesDuringRegistryLookup() {
        PreparedRuleSet replacement = ruleSet("shopping");
        byte[] value = serializer.serialize(RAW, raw());
        var changingRegistry = new MockSchemaRegistryClient() {
            private boolean changed;

            @Override
            public ParsedSchema getSchemaById(int id) throws IOException, RestClientException {
                if (!changed) {
                    assertThat(store.replace(initial.version(), replacement)).isTrue();
                    changed = true;
                }
                return registry.getSchemaById(id);
            }
        };
        var classifier = new ClassificationBatch(new TransactionClassifierImpl(store), new RegisteredAvro(changingRegistry, serializer),
                GROUP, ENRICHED, DLQ);
        var outputVersions = new ArrayList<String>();

        processAndCommit(batch(record(14, KEY, value), record(15, KEY, value)),
                classifier, (topic, key, payload) -> outputVersions.add(
                        ((EnrichedTransaction) deserializer.deserialize(topic, payload))
                                .getClassificationConfigVersion()));

        assertThat(outputVersions).containsExactly(initial.version(), replacement.version());
    }

    @Test
    void distinguishesAnIdleInputTopicFromAnAbsentInputTopic() {
        var broker = new Node(1, "localhost", 29092);
        var replicas = new Node[] {broker};
        consumer.updatePartitions(ENRICHED, List.of(new PartitionInfo(ENRICHED, 1, broker, replicas, replicas)));

        assertThatThrownBy(() -> kafkaConsumer.checkInputTopic(RAW))
                .isInstanceOf(UnknownTopicOrPartitionException.class);

        consumer.updatePartitions(RAW, List.of(new PartitionInfo(RAW, 1, broker, replicas, replicas)));
        kafkaConsumer.checkInputTopic(RAW);
    }

    @Test
    void preservesOriginalBytesAndHeadersForDlqAndContinuesWithTheNextBooking() {
        byte[] invalidKey = {3, 0, (byte) 0xf0};
        var malformed = record(3, invalidKey, BAD_AVRO);
        malformed.headers().add("duplicate", null).add("duplicate", new byte[] {11, 0});
        var tombstone = record(4, null, null);
        byte[] value = serializer.serialize(RAW, RawTransaction.newBuilder(raw())
                .setCounterpartyName(null).setPurpose(null).build());
        List<Object> outputs = new ArrayList<>();

        processAndCommit(batch(malformed, tombstone, record(5, KEY, value)),
                classifier, (topic, key, payload) -> outputs.add(deserializer.deserialize(topic, payload)));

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
        assertThat(committedOffset().offset()).isEqualTo(6);
    }

    @Test
    void routesNonAvroRegistrySchemaIdsToDlqAndContinuesWithTheNextBooking() throws IOException {
        byte[] valid = serializer.serialize(RAW, raw());
        int avroId = ByteBuffer.wrap(valid, 1, Integer.BYTES).getInt();
        int jsonId = avroId + 1;
        int protobufId = avroId + 2;
        List<Integer> lookedUp = new ArrayList<>();
        var rest = new RestService("http://unused") {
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
            var classifier = new ClassificationBatch(new TransactionClassifierImpl(store), new RegisteredAvro(registry, serializer),
                    GROUP, ENRICHED, DLQ);
            byte[] json = ByteBuffer.allocate(6).put((byte) 0).putInt(jsonId).put((byte) 1).array();
            byte[] protobuf = ByteBuffer.allocate(6).put((byte) 0).putInt(protobufId).put((byte) 1).array();
            var records = batch(record(1, KEY, json), record(2, KEY, protobuf), record(3, KEY, valid));
            List<Object> outputs = new ArrayList<>();

            processAndCommit(records, classifier,
                    (topic, key, payload) -> outputs.add(deserializer.deserialize(topic, payload)));

            assertInvalidAvro(outputs.get(0), json);
            assertInvalidAvro(outputs.get(1), protobuf);
            assertThat(outputs.get(2)).isInstanceOf(EnrichedTransaction.class);
            assertThat(lookedUp).containsExactly(jsonId, protobufId, avroId);
            assertThat(committedOffset().offset()).isEqualTo(4);
        }
    }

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

        processAndCommit(records, classifier,
                (topic, key, payload) -> outputs.add(deserializer.deserialize(topic, payload)));

        assertInvalidAvro(outputs.get(0), malformed);
        assertThat(((EnrichedTransaction) outputs.get(1)).getCounterpartyName()).isEqualTo("Müller");
        assertThat(committedOffset().offset()).isEqualTo(3);
    }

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

        processAndCommit(batch, classifier, (topic, key, payload) -> {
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
        assertThat(committedOffset().offset()).isEqualTo(bookings.size());
    }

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

        processAndCommit(batch(record(8, KEY, value)), classifier,
                (topic, key, payload) -> {
                    assertThat(topic).isEqualTo(DLQ);
                    var dead = (DeadLetterRecord) deserializer.deserialize(topic, payload);
                    assertThat(dead.getError().getCode()).isEqualTo("MISSING_BOOKING_CONTEXT");
                    assertThat(dead.getOriginal().getPayload()).isEqualTo(ByteBuffer.wrap(value));
                });

        assertThat(committedOffset().offset()).isEqualTo(9);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void leavesEntireBatchUncommittedIfItsLaterOutputFails(boolean failDlq) {
        byte[] value = serializer.serialize(RAW, raw());
        var records = batch(record(10, KEY, value), record(11, KEY, value),
                record(12, KEY, failDlq ? BAD_AVRO : value));
        List<String> published = new ArrayList<>();
        String failingTopic = failDlq ? DLQ : ENRICHED;

        assertThatThrownBy(() -> processAndCommit(records, classifier,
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
                .hasMessageNotContaining("private failure detail");

        assertThat(published).containsExactly(ENRICHED, ENRICHED);
        assertThat(committedOffset()).isNull();
    }

    @Test
    void retriesRegistryTransportErrorsAndDoesNotTreatAnOutageAsInvalidInput() {
        class OfflineRegistry extends MockSchemaRegistryClient {
            private int attempts;

            @Override
            public ParsedSchema getSchemaById(int id) throws IOException, RestClientException {
                attempts++;
                throw new IOException("Registry unavailable");
            }
        }
        var offline = new OfflineRegistry();
        var offlineClassifier = new ClassificationBatch(new TransactionClassifierImpl(store), new RegisteredAvro(offline, serializer),
                GROUP, ENRICHED, DLQ);
        var records = batch(record(30, KEY, serializer.serialize(RAW, raw())));

        assertThatThrownBy(() -> processAndCommit(records, offlineClassifier,
                (topic, key, payload) -> { throw new AssertionError("Unexpected output to " + topic); }))
                .isInstanceOf(KafkaProcessingFailure.class)
                .hasMessageContaining("offset 30")
                .hasMessageContaining("IOException");

        assertThat(offline.attempts).isEqualTo(3);
        assertThat(committedOffset()).isNull();
    }

    private void processAndCommit(ConsumerRecords<byte[], byte[]> records, ClassificationBatch batch,
                                  ClassificationBatch.Publisher publisher) {
        kafkaConsumer.processAndCommit(records, polled -> batch.process(polled, publisher));
    }

    private OffsetAndMetadata committedOffset() {
        return consumer.committed(Set.of(PARTITION), Duration.ZERO).get(PARTITION);
    }

    private static void assertInvalidAvro(Object output, byte[] original) {
        assertThat(output).isInstanceOfSatisfying(DeadLetterRecord.class, dead -> {
            assertThat(dead.getError().getCode()).isEqualTo("INVALID_AVRO");
            assertThat(dead.getOriginal().getPayload()).isEqualTo(ByteBuffer.wrap(original));
        });
    }

    private static PreparedRuleSet ruleSet(String category) {
        return new RuleSetCompilerImpl().compile(new ClassificationConfig(
                List.of(new Category("uncategorized", "Uncategorized", "active"),
                        new Category("groceries", "Groceries", "active"),
                        new Category("shopping", "Shopping", "active")),
                List.of(new Rule("shop", category, 10, "Supermarket", null, null)),
                List.of()));
    }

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

    private static ConsumerRecord<byte[], byte[]> record(long offset, byte[] key, byte[] value) {
        return new ConsumerRecord<>(RAW, PARTITION.partition(), offset, key, value);
    }

    @SafeVarargs
    private static ConsumerRecords<byte[], byte[]> batch(ConsumerRecord<byte[], byte[]>... records) {
        return new ConsumerRecords<>(Map.of(PARTITION, List.of(records)));
    }
}
