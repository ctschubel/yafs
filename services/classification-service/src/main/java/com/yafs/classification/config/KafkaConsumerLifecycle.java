package com.yafs.classification.config;

import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.repository.KafkaHandler;
import java.time.Duration;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

public final class KafkaConsumerLifecycle implements SmartLifecycle {
    private static final Logger LOG = LoggerFactory.getLogger(KafkaConsumerLifecycle.class);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(15);

    private final KafkaHandler handler;
    private final Consumer<KafkaProcessingFailure> onFailure;
    private volatile boolean active;
    private volatile Thread worker;

    public KafkaConsumerLifecycle(KafkaHandler handler, Consumer<KafkaProcessingFailure> onFailure) {
        this.handler = handler;
        this.onFailure = onFailure;
    }

    @Override
    public synchronized void start() {
        if (worker == null) {
            active = true;
            worker = new Thread(this::consume, "classification-kafka-consumer");
            worker.setDaemon(true);
            worker.start();
        }
    }

    @Override
    public void stop() {
        Thread stopping;
        synchronized (this) {
            active = false;
            stopping = worker;
        }
        if (stopping == null || stopping == Thread.currentThread()) {
            return;
        }

        try {
            stopping.join(SHUTDOWN_TIMEOUT.toMillis());
            if (stopping.isAlive()) {
                LOG.warn("Kafka consumer did not stop within {} seconds", SHUTDOWN_TIMEOUT.toSeconds());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return worker != null;
    }

    private void consume() {
        KafkaProcessingFailure failure = null;
        boolean failedWhileActive;
        try {
            handler.run(() -> active);
        } catch (RuntimeException error) {
            failure = error instanceof KafkaProcessingFailure processingFailure
                    ? processingFailure
                    : new KafkaProcessingFailure("Kafka worker", error);
        } finally {
            synchronized (this) {
                failedWhileActive = active && failure != null;
                active = false;
                worker = null;
            }
        }
        if (failedWhileActive) {
            onFailure.accept(failure);
        }
    }
}
