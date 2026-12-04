package com.yafs.classification.repository;

/** Publishes records that the batch listener must confirm before acknowledging the input batch. */
@FunctionalInterface
public interface KafkaRecordProducer {
    /**
     * Publishes one Kafka record and returns after the broker acknowledges it.
     *
     * @param topic destination topic
     * @param key record key, which may be {@code null}
     * @param value serialized event payload
     * @throws RuntimeException if publication or confirmation fails
     */
    void publish(String topic, byte[] key, byte[] value);
}
