package com.yafs.classification.repository;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;

public interface KafkaRecordConsumer extends AutoCloseable {
    /**
     * Commits a polled batch only after the callback returns successfully.
     * The callback must wait for all required writes to be acknowledged.
     */
    void consumeBatches(String topic, BooleanSupplier active, Consumer<ConsumerRecords<byte[], byte[]>> process);

    @Override
    void close();
}
