package com.yafs.classification.config;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.DescribeTopicsOptions;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Reports a cached Kafka topic probe result and marks the service unavailable while any batch is retrying.
 */
public final class KafkaReadinessHealthIndicator implements HealthIndicator, AutoCloseable {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(2);

    private final Admin admin;
    private final String rawTopic;
    private final AtomicInteger retryingBatches = new AtomicInteger();
    private volatile boolean inputTopicReady;

    /**
     * Creates a readiness indicator that owns its admin client.
     *
     * @param admin Kafka admin client used for topic metadata requests
     * @param rawTopic input topic whose partitions must have leaders
     */
    public KafkaReadinessHealthIndicator(Admin admin, String rawTopic) {
        this.admin = admin;
        this.rawTopic = rawTopic;
    }

    /** Refreshes the cached input-topic status with a bounded metadata request. */
    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
    public void refresh() {
        try {
            var topics = admin.describeTopics(List.of(rawTopic),
                    new DescribeTopicsOptions().timeoutMs((int) REQUEST_TIMEOUT.toMillis()))
                    .allTopicNames().get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            var partitions = topics.get(rawTopic).partitions();
            inputTopicReady = !partitions.isEmpty()
                    && partitions.stream().allMatch(partition -> partition.leader() != null
                            && !partition.leader().isEmpty());
        } catch (InterruptedException interrupted) {
            inputTopicReady = false;
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            inputTopicReady = false;
        }
    }

    /** Marks a batch as waiting to be retried. */
    public void beginBatchRetry() {
        retryingBatches.incrementAndGet();
    }

    /** Removes a batch from the readiness indicator's count of pending retries. */
    public void endBatchRetry() {
        retryingBatches.decrementAndGet();
    }

    /**
     * Reports readiness from the latest topic probe and current retry count.
     *
     * @return {@code UP} when the input topic is available and no batch is retrying, or {@code
     *         OUT_OF_SERVICE} otherwise
     */
    @Override
    public Health health() {
        return inputTopicReady && retryingBatches.get() == 0 ? Health.up().build() : Health.outOfService().build();
    }

    /** Closes the admin client with a bounded wait for pending operations. */
    @Override
    public void close() {
        admin.close(Duration.ofSeconds(1));
    }
}
