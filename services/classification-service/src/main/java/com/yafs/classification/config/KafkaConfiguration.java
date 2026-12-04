package com.yafs.classification.config;

import com.yafs.classification.domain.TransactionClassifier;
import com.yafs.classification.domain.impl.TransactionClassifierImpl;
import com.yafs.classification.model.KafkaTopics;
import com.yafs.classification.repository.KafkaHandler;
import com.yafs.classification.repository.RuleSetStore;
import com.yafs.classification.repository.impl.KafkaHandlerImpl;
import com.yafs.classification.repository.impl.KafkaRecordConsumerImpl;
import com.yafs.classification.repository.impl.KafkaRecordProducerImpl;
import com.yafs.classification.repository.impl.RegisteredAvro;
import java.time.Duration;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class KafkaConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(KafkaConfiguration.class);
    private static final int DELIVERY_TIMEOUT_MS = 8_000;

    @Bean
    public KafkaConsumerLifecycle kafkaConsumerLifecycle(KafkaHandler handler, ConfigurableApplicationContext context) {
        return new KafkaConsumerLifecycle(handler, failure -> {
            LOG.error("Classification stopped: {}", failure.getMessage());
            System.exit(SpringApplication.exit(context, () -> 1));
        });
    }

    @Bean
    public TransactionClassifier transactionClassifier(RuleSetStore rules) {
        return new TransactionClassifierImpl(rules);
    }

    @Bean
    public KafkaHandler kafkaHandler(TransactionClassifier classifier,
                                     @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                                     @Value("${yafs.classification.kafka.schema-registry-url}") String registryUrl,
                                     @Value("${yafs.classification.kafka.consumer-group}") String consumerGroup,
                                     @Value("${yafs.classification.kafka.raw-topic}") String rawTopic,
                                     @Value("${yafs.classification.kafka.enriched-topic}") String enrichedTopic,
                                     @Value("${yafs.classification.kafka.dead-letter-topic}") String deadLetterTopic) {
        return new KafkaHandlerImpl(classifier, new KafkaTopics(consumerGroup, rawTopic, enrichedTopic, deadLetterTopic),
                () -> RegisteredAvro.open(registryUrl),
                () -> new KafkaRecordConsumerImpl(new KafkaConsumer<>(consumerConfig(bootstrapServers, consumerGroup))),
                () -> new KafkaRecordProducerImpl(new KafkaProducer<>(producerConfig(bootstrapServers)),
                        Duration.ofMillis(DELIVERY_TIMEOUT_MS + 1000L)));
    }

    private static Map<String, Object> consumerConfig(String bootstrapServers, String consumerGroup) {
        return Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, consumerGroup,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, 600_000,
                ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 10);
    }

    private static Map<String, Object> producerConfig(String bootstrapServers) {
        return Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true,
                ProducerConfig.MAX_BLOCK_MS_CONFIG, 3_000,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 2_000,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, DELIVERY_TIMEOUT_MS,
                ProducerConfig.RETRIES_CONFIG, 2,
                ProducerConfig.RETRY_BACKOFF_MS_CONFIG, 250);
    }
}
