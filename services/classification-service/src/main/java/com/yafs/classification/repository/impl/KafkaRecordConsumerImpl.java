package com.yafs.classification.repository.impl;

import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.repository.KafkaRecordConsumer;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.RetriableException;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;

public final class KafkaRecordConsumerImpl implements KafkaRecordConsumer {
    private static final Duration IO_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(500);
    private static final Duration IDLE_BROKER_CHECK_INTERVAL = Duration.ofSeconds(10);

    private final Consumer<byte[], byte[]> consumer;

    public KafkaRecordConsumerImpl(Consumer<byte[], byte[]> consumer) {
        this.consumer = consumer;
    }

    @Override
    public void consumeBatches(String topic, BooleanSupplier active,
                               java.util.function.Consumer<ConsumerRecords<byte[], byte[]>> process) {
        consumer.subscribe(List.of(topic));
        long lastBrokerContact = System.nanoTime();
        while (active.getAsBoolean()) {
            var records = Retry.run(() -> consumer.poll(POLL_TIMEOUT), RetriableException.class::isInstance);
            if (!records.isEmpty()) {
                processAndCommit(records, process);
                lastBrokerContact = System.nanoTime();
            } else if (System.nanoTime() - lastBrokerContact >= IDLE_BROKER_CHECK_INTERVAL.toNanos()) {
                // An empty poll does not confirm that the broker or the input topic is still available.
                checkInputTopic(topic);
                lastBrokerContact = System.nanoTime();
            }
        }
    }

    void processAndCommit(ConsumerRecords<byte[], byte[]> batch,
                          java.util.function.Consumer<ConsumerRecords<byte[], byte[]>> process) {
        if (batch.isEmpty()) {
            return;
        }

        process.accept(batch);
        Map<TopicPartition, OffsetAndMetadata> offsets = new HashMap<>();
        for (TopicPartition partition : batch.partitions()) {
            var records = batch.records(partition);
            var last = records.get(records.size() - 1);
            offsets.put(partition, new OffsetAndMetadata(last.offset() + 1));
        }
        try {
            Retry.run(() -> {
                consumer.commitSync(offsets, IO_TIMEOUT);
                return null;
            }, RetriableException.class::isInstance);
        } catch (RuntimeException failure) {
            var first = batch.iterator().next();
            var partition = new TopicPartition(first.topic(), first.partition());
            throw new KafkaProcessingFailure("Committing batch beginning at " + partition + " offset " + first.offset(),
                    failure);
        }
    }

    void checkInputTopic(String topic) {
        Retry.run(() -> {
            var partitions = consumer.listTopics(IO_TIMEOUT).get(topic);
            if (partitions == null || partitions.isEmpty()) {
                throw new UnknownTopicOrPartitionException("Input topic unavailable: " + topic);
            }
            return null;
        }, RetriableException.class::isInstance);
    }

    @Override
    public void close() {
        consumer.close(IO_TIMEOUT);
    }
}
