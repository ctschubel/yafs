package com.yafs.classification.repository;

public interface KafkaRecordProducer extends AutoCloseable {
    void publish(String topic, byte[] key, byte[] value);

    @Override
    void close();
}
