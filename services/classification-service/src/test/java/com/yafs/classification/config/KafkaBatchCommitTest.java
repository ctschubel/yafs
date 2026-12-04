package com.yafs.classification.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.yafs.classification.model.InvalidRawRecord;
import com.yafs.classification.repository.TransactionEventCodec;
import com.yafs.classification.repository.impl.ClassificationBatchListener;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.SendResult;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import yafs.events.RawTransaction;

/**
 * Verifies broker offsets and readiness while a batch awaits publishing confirmation and retries after a
 * transient failure.
 */
@SpringJUnitConfig({KafkaConfiguration.class, RuleSetConfiguration.class, ClassificationKafkaShutdown.class,
        KafkaBatchCommitTest.TestWiring.class})
@TestPropertySource(locations = "classpath:application.properties", properties = {
    "spring.kafka.bootstrap-servers=${test.kafka.brokers}",
    "spring.kafka.listener.auto-startup=false",
    "spring.kafka.consumer.max-poll-records=2",
    "yafs.classification.kafka.raw-topic=" + KafkaBatchCommitTest.RAW,
    "yafs.classification.kafka.enriched-topic=" + KafkaBatchCommitTest.ENRICHED,
    "yafs.classification.kafka.dead-letter-topic=" + KafkaBatchCommitTest.DLQ,
    "yafs.classification.kafka.consumer-group=" + KafkaBatchCommitTest.GROUP
})
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "test.kafka.brokers",
        topics = {KafkaBatchCommitTest.RAW, KafkaBatchCommitTest.ENRICHED, KafkaBatchCommitTest.DLQ})
@DirtiesContext
class KafkaBatchCommitTest {
    static final String RAW = "batch-test-raw";
    static final String ENRICHED = "batch-test-enriched";
    static final String DLQ = "batch-test-dlq";
    static final String GROUP = "batch-test-group";
    private static final String TRANSACTION_ID = "a".repeat(64);

    @Autowired
    private EmbeddedKafkaBroker broker;
    @Autowired
    private GatedKafkaTemplate kafka;
    @Autowired
    private KafkaListenerEndpointRegistry listeners;
    @Autowired
    private KafkaReadinessHealthIndicator readiness;

    /**
     * Holds a DLQ send future open, fails the first attempt, and verifies that the retry publishes the
     * entire batch before committing.
     */
    @Test
    void retriesTheWholeBatchAndCommitsOnlyAfterTheLastConfirmation() throws Exception {
        byte[] key = TRANSACTION_ID.getBytes(StandardCharsets.UTF_8);
        kafka.send(RAW, key, new byte[] {1}).get(10, TimeUnit.SECONDS);
        kafka.send(RAW, key, new byte[] {2}).get(10, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(
                () -> assertThat(readiness.health().getStatus()).isEqualTo(Status.UP));

        var listener = listeners.getListenerContainer(ClassificationBatchListener.ID);
        try (var admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()))) {
            listener.start();
            var firstAttempt = kafka.dlqAttempts.poll(10, TimeUnit.SECONDS);
            assertThat(firstAttempt).isNotNull();
            assertThat(KafkaTestUtils.getCurrentOffset(admin, GROUP, RAW, 0)).isNull();
            firstAttempt.completeExceptionally(new TimeoutException("DLQ acknowledgement unavailable"));

            var retryAttempt = kafka.dlqAttempts.poll(10, TimeUnit.SECONDS);
            assertThat(retryAttempt).isNotNull();
            assertThat(listener.isRunning()).isTrue();
            assertThat(readiness.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
            assertThat(KafkaTestUtils.getCurrentOffset(admin, GROUP, RAW, 0)).isNull();
            retryAttempt.complete(null);

            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                var offset = KafkaTestUtils.getCurrentOffset(admin, GROUP, RAW, 0);
                assertThat(offset).isNotNull();
                assertThat(offset.offset()).isEqualTo(2);
                assertThat(readiness.health().getStatus()).isEqualTo(Status.UP);
            });

            var enriched = new TopicPartition(ENRICHED, 0);
            var dlq = new TopicPartition(DLQ, 0);
            var endOffsets = admin.listOffsets(Map.of(enriched, OffsetSpec.latest(), dlq, OffsetSpec.latest()))
                    .all().get(10, TimeUnit.SECONDS);
            assertThat(endOffsets.get(enriched).offset()).isEqualTo(2);
            assertThat(endOffsets.get(dlq).offset()).isEqualTo(1);
        } finally {
            listener.stop();
        }
    }

    /** Registers the controllable Kafka template and synthetic codec for the embedded broker test. */
    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(KafkaAutoConfiguration.class)
    static class TestWiring {
        /** Creates the deterministic codec used by the batch test. */
        @Bean
        @Primary
        SyntheticCodec syntheticCodec() {
            return new SyntheticCodec();
        }

        /** Creates a template that allows the test to control when each DLQ send completes. */
        @Bean
        GatedKafkaTemplate kafkaTemplate(ProducerFactory<byte[], byte[]> factory) {
            return new GatedKafkaTemplate(factory);
        }
    }

    /** Delays DLQ sends behind futures that the test can release or fail. */
    static class GatedKafkaTemplate extends KafkaTemplate<byte[], byte[]> {
        private final LinkedBlockingQueue<CompletableFuture<Void>> dlqAttempts = new LinkedBlockingQueue<>();

        /** Creates a gated template backed by the embedded broker's producer factory. */
        GatedKafkaTemplate(ProducerFactory<byte[], byte[]> factory) {
            super(factory);
        }

        /** Returns a controllable future for DLQ sends and delegates other sends immediately. */
        @Override
        public CompletableFuture<SendResult<byte[], byte[]>> send(String topic, byte[] key, byte[] payload) {
            if (DLQ.equals(topic)) {
                var gate = new CompletableFuture<Void>();
                dlqAttempts.add(gate);
                return gate.thenCompose(ignored -> super.send(topic, key, payload));
            }
            return super.send(topic, key, payload);
        }
    }

    /** Maps single-byte inputs to a valid synthetic booking or an invalid Avro error. */
    static class SyntheticCodec implements TransactionEventCodec {
        /** Rejects even payloads and returns a fixed valid booking for odd payloads. */
        @Override
        public RawTransaction decode(byte[] payload) {
            if (payload[0] % 2 == 0) {
                throw new InvalidRawRecord.Error(InvalidRawRecord.INVALID_AVRO);
            }
            return RawTransaction.newBuilder()
                    .setTransactionId(TRANSACTION_ID)
                    .setUserId("synthetic-user")
                    .setAccountIban("DE02120300000000202051")
                    .setBookingDate("2026-11-30")
                    .setAmount("-15.01")
                    .setCurrency("EUR")
                    .build();
        }

        /** Returns synthetic output bytes for the embedded broker scenarios. */
        @Override
        public byte[] encode(String topic, SpecificRecord value) {
            return new byte[] {1};
        }

        /** Completes fixture teardown without resource cleanup because the codec owns no clients. */
        @Override
        public void close() {
        }
    }
}
