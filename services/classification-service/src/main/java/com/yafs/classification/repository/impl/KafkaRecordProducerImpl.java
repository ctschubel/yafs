package com.yafs.classification.repository.impl;

import com.yafs.classification.repository.KafkaRecordProducer;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.RetriableException;

public final class KafkaRecordProducerImpl implements KafkaRecordProducer {
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(5);

    private final Producer<byte[], byte[]> producer;
    private final Duration acknowledgementTimeout;

    public KafkaRecordProducerImpl(Producer<byte[], byte[]> producer, Duration acknowledgementTimeout) {
        this.producer = producer;
        this.acknowledgementTimeout = acknowledgementTimeout;
    }

    @Override
    public void publish(String topic, byte[] key, byte[] value) {
        // Retry metadata lookup before submitting the record. An uncertain delivery must not be submitted again here.
        Retry.run(() -> producer.partitionsFor(topic), RetriableException.class::isInstance);
        var confirmed = producer.send(new ProducerRecord<>(topic, key, value));
        try {
            confirmed.get(acknowledgementTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException failure) {
            throw new IllegalStateException(failure.getCause());
        } catch (TimeoutException failure) {
            throw new IllegalStateException(failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptException(interrupted);
        }
    }

    @Override
    public void close() {
        producer.close(CLOSE_TIMEOUT);
    }
}
