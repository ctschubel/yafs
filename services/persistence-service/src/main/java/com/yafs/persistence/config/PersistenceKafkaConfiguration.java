package com.yafs.persistence.config;

import com.yafs.persistence.repository.TransactionRepository;
import com.yafs.persistence.repository.impl.EnrichedEventDeserializer;
import com.yafs.persistence.repository.impl.EnrichedTransactionListener;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ContainerCustomizer;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties.AssignmentCommitOption;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.LoggingProducerListener;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.util.backoff.FixedBackOff;
import yafs.events.DeadLetterRecord;

/** Wires the persistence Kafka listener, schema registry, and offset error policy. */
@Configuration(proxyBeanMethods = false)
public class PersistenceKafkaConfiguration {
    /**
     * Configures Confluent Avro deserialization using this service's Kafka registry settings.
     *
     * @param kafka Spring Boot Kafka configuration
     * @param registryUrl schema registry endpoint
     * @return the codec used by the listener
     */
    @Bean
    public EnrichedEventDeserializer enrichedEventDeserializer(KafkaProperties kafka,
            @Value("${yafs.persistence.kafka.schema-registry-url}") String registryUrl) {
        Map<String, String> settings = new HashMap<>(kafka.getProperties());
        settings.putAll(kafka.getConsumer().getProperties());
        settings.put("schema.registry.url", registryUrl);
        return new EnrichedEventDeserializer(registryUrl, settings);
    }

    /**
     * Creates the consumer that stores transactions or publishes dead letters.
     *
     * @param repository synchronous transaction store
     * @param deserializer codec for incoming Confluent events
     * @param producer Kafka producer for dead-letter events
     * @param group consumer group recorded in dead letters
     * @param deadLetterTopic topic receiving permanently invalid records
     * @return the record listener
     */
    @Bean
    public EnrichedTransactionListener enrichedTransactionListener(TransactionRepository repository,
            EnrichedEventDeserializer deserializer, KafkaTemplate<String, DeadLetterRecord> producer,
            @Value("${yafs.persistence.kafka.consumer-group}") String group,
            @Value("${yafs.persistence.kafka.dead-letter-topic}") String deadLetterTopic) {
        return new EnrichedTransactionListener(repository, deserializer, producer, group, deadLetterTopic);
    }

    /**
     * Gives newly provisioned dead-letter topics enough room for the original record and its Avro envelope.
     *
     * @param topic configured dead-letter topic name
     * @param maxMessageBytes record batch size limit for the topic
     * @return the Kafka Admin topic declaration using broker defaults for partition count and replication
     */
    @Bean
    @ConditionalOnProperty(name = "spring.kafka.listener.auto-startup", havingValue = "true", matchIfMissing = true)
    public NewTopic persistenceDeadLetterTopic(@Value("${yafs.persistence.kafka.dead-letter-topic}") String topic,
            @Value("${yafs.persistence.kafka.dead-letter-max-message-bytes}") String maxMessageBytes) {
        return TopicBuilder.name(topic).config(TopicConfig.MAX_MESSAGE_BYTES_CONFIG, maxMessageBytes).build();
    }

    /**
     * Retries processing exceptions indefinitely with a delay and keeps failed offsets uncommitted.
     *
     * @return the error handler configured for Spring Kafka
     */
    @Bean
    public DefaultErrorHandler persistenceKafkaErrorHandler() {
        var handler = new DefaultErrorHandler((record, failure) -> {
            throw new IllegalStateException("Processing must succeed before the offset can be committed", failure);
        }, new FixedBackOff(1_000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.setClassifications(Map.of(), true);
        handler.setAckAfterHandle(false);
        return handler;
    }

    /**
     * Disables commits on assignment and bounds Kafka commit and shutdown waits.
     *
     * @return the listener container customizer
     */
    @Bean
    public ContainerCustomizer<Object, Object, ConcurrentMessageListenerContainer<Object, Object>>
            persistenceContainerCustomizer() {
        return container -> {
            var properties = container.getContainerProperties();
            properties.setAssignmentCommitOption(AssignmentCommitOption.NEVER);
            properties.setSyncCommitTimeout(Duration.ofSeconds(5));
            properties.setCommitRetries(2);
            properties.setShutdownTimeout(15_000);
        };
    }

    /**
     * Logs publishing failures without printing original keys or transaction payloads.
     *
     * @return the Kafka producer listener
     */
    @Bean
    public ProducerListener<Object, Object> kafkaProducerListener() {
        var listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }
}
