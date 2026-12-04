package com.yafs.classification.config;

import com.yafs.classification.domain.TransactionClassifier;
import com.yafs.classification.domain.impl.TransactionClassifierImpl;
import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.repository.KafkaRecordProducer;
import com.yafs.classification.repository.RuleSetStore;
import com.yafs.classification.repository.TransactionEventCodec;
import com.yafs.classification.repository.impl.ClassificationBatchListener;
import com.yafs.classification.repository.impl.KafkaRecordProducerImpl;
import com.yafs.classification.repository.impl.RegisteredAvro;
import java.time.Duration;
import java.util.Map;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.errors.RetriableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.config.ContainerCustomizer;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties.AssignmentCommitOption;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

/** Wires the classification Kafka listener, transport adapters, readiness probe, and error policy. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class KafkaConfiguration {
    /**
     * Creates a classifier that obtains the active local rule snapshot for each booking.
     *
     * @param rules store that supplies the active snapshot
     * @return the classifier used by the listener
     */
    @Bean
    public TransactionClassifier transactionClassifier(RuleSetStore rules) {
        return new TransactionClassifierImpl(rules);
    }

    /**
     * Creates the Avro codec used for incoming and outgoing events.
     *
     * @param registryUrl URL of the schema registry
     * @return a codec managed by the application context
     */
    @Bean
    public TransactionEventCodec transactionEventCodec(
            @Value("${yafs.classification.kafka.schema-registry-url}") String registryUrl) {
        return RegisteredAvro.open(registryUrl);
    }

    /**
     * Creates a publisher that waits for Kafka acknowledgments within the delivery timeout plus a short
     * margin.
     *
     * @param template the Spring Kafka producer template
     * @param deliveryTimeoutMs configured producer delivery timeout in milliseconds
     * @return the synchronous publishing adapter
     */
    @Bean
    public KafkaRecordProducer kafkaRecordProducer(KafkaTemplate<byte[], byte[]> template,
            @Value("${spring.kafka.producer.properties[delivery.timeout.ms]}") long deliveryTimeoutMs) {
        return new KafkaRecordProducerImpl(template, Duration.ofMillis(deliveryTimeoutMs + 1_000));
    }

    /**
     * Wires the batch listener with its classification, serialization, and publishing dependencies.
     *
     * @param classifier classification logic for a single booking
     * @param codec Avro event codec
     * @param producer publisher that waits for acknowledgment
     * @param consumerGroup consumer group recorded in dead-letter events
     * @param enrichedTopic topic for classified bookings
     * @param deadLetterTopic topic for permanently invalid input
     * @return the Spring Kafka batch listener
     */
    @Bean
    public ClassificationBatchListener classificationBatchListener(
            TransactionClassifier classifier, TransactionEventCodec codec, KafkaRecordProducer producer,
            @Value("${yafs.classification.kafka.consumer-group}") String consumerGroup,
            @Value("${yafs.classification.kafka.enriched-topic}") String enrichedTopic,
            @Value("${yafs.classification.kafka.dead-letter-topic}") String deadLetterTopic) {
        return new ClassificationBatchListener(classifier, codec, producer, consumerGroup, enrichedTopic, deadLetterTopic);
    }

    /**
     * Creates the indicator that probes the input topic in the background.
     *
     * @param kafkaAdmin source of the configured Kafka admin client settings
     * @param rawTopic input topic to probe
     * @return the indicator included in the Actuator readiness group
     */
    @Bean
    public KafkaReadinessHealthIndicator kafkaReadiness(KafkaAdmin kafkaAdmin,
            @Value("${yafs.classification.kafka.raw-topic}") String rawTopic) {
        return new KafkaReadinessHealthIndicator(Admin.create(kafkaAdmin.getConfigurationProperties()), rawTopic);
    }

    /**
     * Configures Spring Kafka to retry a full batch on transient failures and request process shutdown on
     * fatal failures.
     *
     * @param shutdown coordinator for fatal failures
     * @param readiness indicator that tracks pending batch retries
     * @return the handler installed on the listener container
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(ClassificationKafkaShutdown shutdown,
                                                  KafkaReadinessHealthIndicator readiness) {
        var handler = new DefaultErrorHandler((record, failure) -> {
            throw stop(shutdown, failure);
        }, new FixedBackOff(1_000, FixedBackOff.UNLIMITED_ATTEMPTS)) {
            /**
             * Keeps readiness down while Spring Kafka retries the full batch. A fatal failure exits
             * through the shutdown coordinator.
             */
            @Override
            public void handleBatch(Exception failure, ConsumerRecords<?, ?> batch, Consumer<?, ?> consumer,
                                    MessageListenerContainer container, Runnable retry) {
                if (!isRetryable(failure)) {
                    throw stop(shutdown, failure);
                }
                readiness.beginBatchRetry();
                try {
                    super.handleBatch(failure, batch, consumer, container, retry);
                } catch (org.apache.kafka.common.KafkaException consumerFailure) {
                    if (container.isRunning() && !isRetryable(consumerFailure)) {
                        throw stop(shutdown, consumerFailure);
                    }
                    throw consumerFailure;
                } finally {
                    readiness.endBatchRetry();
                }
            }

            /**
             * Lets the consumer continue after a retryable exception outside a batch and requests shutdown
             * after a fatal one.
             */
            @Override
            public void handleOtherException(Exception failure, Consumer<?, ?> consumer,
                                             MessageListenerContainer container, boolean batchListener) {
                if (!isRetryable(failure)) {
                    throw stop(shutdown, failure);
                }
            }
        };
        handler.setClassifications(Map.of(KafkaProcessingFailure.Retryable.class, true, RetriableException.class, true),
                false);
        handler.setAckAfterHandle(false);
        return handler;
    }

    /**
     * Disables commits on partition assignment and sets time limits for synchronous commits and shutdown.
     *
     * @return the listener container customizer
     */
    @Bean
    public ContainerCustomizer<Object, Object, ConcurrentMessageListenerContainer<Object, Object>>
            classificationContainerCustomizer() {
        return container -> {
            var properties = container.getContainerProperties();
            properties.setAssignmentCommitOption(AssignmentCommitOption.NEVER);
            properties.setSyncCommitTimeout(Duration.ofSeconds(5));
            properties.setCommitRetries(2);
            properties.setShutdownTimeout(15_000);
        };
    }

    /**
     * Recognizes transient Kafka failures and the producer adapter's retryable failure type through
     * exception wrappers.
     */
    private static boolean isRetryable(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof KafkaProcessingFailure.Retryable || cause instanceof RetriableException) {
                return true;
            }
        }
        return false;
    }

    /** Requests fatal shutdown and returns an exception for the container to propagate. */
    private static KafkaException stop(ClassificationKafkaShutdown shutdown, Exception failure) {
        shutdown.exit();
        return new KafkaException("Fatal classification failure", failure);
    }
}
