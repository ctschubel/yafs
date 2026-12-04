package com.yafs.classification.repository.impl;

import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.repository.KafkaRecordProducer;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.RetriableException;
import org.springframework.kafka.core.KafkaTemplate;

/** Adapts Spring Kafka's asynchronous sender to the listener's acknowledged publish operation. */
public final class KafkaRecordProducerImpl implements KafkaRecordProducer {
    private final KafkaTemplate<byte[], byte[]> producer;
    private final Duration acknowledgementTimeout;

    /**
     * Creates an acknowledged Kafka publisher.
     *
     * @param producer Kafka template configured for byte arrays
     * @param acknowledgementTimeout maximum wait for the broker acknowledgment after submission
     */
    public KafkaRecordProducerImpl(KafkaTemplate<byte[], byte[]> producer, Duration acknowledgementTimeout) {
        this.producer = producer;
        this.acknowledgementTimeout = acknowledgementTimeout;
    }

    /** {@inheritDoc} */
    @Override
    public void publish(String topic, byte[] key, byte[] value) {
        try {
            // Retry metadata lookup before submitting the record. The listener retries whole batches.
            Retry.run(() -> producer.partitionsFor(topic), RetriableException.class::isInstance);
            var confirmed = producer.send(topic, key, value);
            confirmed.get(acknowledgementTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException failure) {
            throw sendFailure(topic, failure.getCause());
        } catch (TimeoutException failure) {
            throw new KafkaProcessingFailure.Retryable("Awaiting Kafka confirmation from " + topic, failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptException(interrupted);
        } catch (RuntimeException failure) {
            throw sendFailure(topic, failure);
        }
    }

    /** Recognizes retryable Kafka errors through producer exception wrappers. */
    private static RuntimeException sendFailure(String topic, Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof RetriableException) {
                return new KafkaProcessingFailure.Retryable("Publishing to " + topic, failure);
            }
        }
        return new IllegalStateException(failure);
    }
}
