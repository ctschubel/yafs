package com.yafs.classification.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.yafs.classification.repository.TransactionEventCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.SendResult;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

/** Tests the fatal shutdown contract in a child JVM connected to an embedded Kafka broker. */
class KafkaFatalShutdownTest {
    private static final String RAW = "fatal-test-raw";
    private static final String DLQ = "fatal-test-dlq";
    private static final String GROUP = "fatal-test-group";

    /** Verifies that an interrupted send exits with status 1 and leaves the input offset uncommitted. */
    @Test
    void exitsWithNoOffsetWhenAnInterruptedSendPreventsConsumerCleanup(@TempDir Path temp) throws Exception {
        var broker = new EmbeddedKafkaKraftBroker(1, 1, RAW, DLQ);
        broker.afterPropertiesSet();
        try {
            try (var producer = new KafkaProducer<>(KafkaTestUtils.producerProps(broker),
                    new ByteArraySerializer(), new ByteArraySerializer())) {
                producer.send(new ProducerRecord<>(RAW, new byte[] {1}, new byte[] {2})).get(10, TimeUnit.SECONDS);
            }

            var log = temp.resolve("fatal-shutdown.log");
            var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                    InterruptedApplication.class.getName(), broker.getBrokersAsString())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                assertThat(child.waitFor(35, TimeUnit.SECONDS))
                        .withFailMessage("Child JVM did not exit. Output:%n%s", Files.readString(log)).isTrue();
                assertThat(child.exitValue()).withFailMessage("Child output:%n%s", Files.readString(log)).isEqualTo(1);
                assertThat(Files.readString(log)).contains("Fatal classification failure", "InterruptedException");
                assertThat(KafkaTestUtils.getCurrentOffset(broker.getBrokersAsString(), GROUP, RAW, 0)).isNull();
            } finally {
                if (child.isAlive()) {
                    child.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                }
            }
        } finally {
            broker.destroy();
        }
    }

    /**
     * Bootstraps the production listener and shutdown wiring with a producer that interrupts the Kafka
     * thread.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({KafkaConfiguration.class, RuleSetConfiguration.class, ClassificationKafkaShutdown.class})
    public static class InterruptedApplication {
        /**
         * Runs the child application against the parent test's embedded broker.
         *
         * @param args broker bootstrap address as the first argument
         */
        public static void main(String[] args) {
            new SpringApplicationBuilder(InterruptedApplication.class).web(WebApplicationType.NONE).run(
                    "--spring.kafka.bootstrap-servers=" + args[0],
                    "--yafs.classification.kafka.raw-topic=" + RAW,
                    "--yafs.classification.kafka.dead-letter-topic=" + DLQ,
                    "--yafs.classification.kafka.consumer-group=" + GROUP,
                    "--logging.level.root=WARN");
        }

        /** Supplies a synthetic codec so the child application needs only the Kafka broker. */
        @Bean
        @Primary
        public TransactionEventCodec syntheticCodec() {
            return new KafkaBatchCommitTest.SyntheticCodec();
        }

        /**
         * Creates a Kafka template that leaves sends pending and interrupts the caller before it can await
         * confirmation.
         */
        @Bean
        public KafkaTemplate<byte[], byte[]> kafkaTemplate(ProducerFactory<byte[], byte[]> factory) {
            return new KafkaTemplate<>(factory) {
                /** Simulates interruption during a pending send acknowledgment. */
                @Override
                public CompletableFuture<SendResult<byte[], byte[]>> send(String topic, byte[] key, byte[] value) {
                    Thread.currentThread().interrupt();
                    return new CompletableFuture<>();
                }
            };
        }
    }
}
