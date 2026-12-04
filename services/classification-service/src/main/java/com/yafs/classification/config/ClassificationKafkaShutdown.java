package com.yafs.classification.config;

import com.yafs.classification.repository.impl.ClassificationBatchListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.event.ConsumerFailedToStartEvent;
import org.springframework.kafka.event.ConsumerStoppedEvent;
import org.springframework.kafka.event.KafkaEvent;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

/** Coordinates a bounded shutdown and exits with status 1 after a fatal Kafka failure. */
@Component
public final class ClassificationKafkaShutdown {
    private static final Logger LOG = LoggerFactory.getLogger(ClassificationKafkaShutdown.class);
    private static final long CONSUMER_STOP_SECONDS = 15;
    private static final long PROCESS_EXIT_SECONDS = 20;

    private final ConfigurableApplicationContext context;
    private final ObjectProvider<KafkaListenerEndpointRegistry> listeners;
    private final AtomicBoolean exiting = new AtomicBoolean();

    /**
     * Creates the shutdown coordinator for the classification application.
     *
     * @param context application context to close before exiting
     * @param listeners provider for the Spring Kafka listener registry
     */
    public ClassificationKafkaShutdown(ConfigurableApplicationContext context,
                                       ObjectProvider<KafkaListenerEndpointRegistry> listeners) {
        this.context = context;
        this.listeners = listeners;
    }

    /**
     * Requests shutdown when the classification consumer stops abnormally.
     *
     * @param event the consumer's stop notification
     */
    @EventListener
    public void onConsumerStopped(ConsumerStoppedEvent event) {
        if (isClassificationListener(event)
                && (event.getReason() != ConsumerStoppedEvent.Reason.NORMAL
                    || !event.getSource(MessageListenerContainer.class).isInExpectedState())) {
            exit();
        }
    }

    /**
     * Requests shutdown when the classification consumer thread fails to start.
     *
     * @param event the consumer startup failure notification
     */
    @EventListener
    public void onConsumerFailedToStart(ConsumerFailedToStartEvent event) {
        if (isClassificationListener(event)) {
            exit();
        }
    }

    /** Checks the parent container's listener ID so child consumer events are attributed correctly. */
    private static boolean isClassificationListener(KafkaEvent event) {
        return ClassificationBatchListener.ID.equals(
                event.getContainer(MessageListenerContainer.class).getListenerId());
    }

    /**
     * Pauses the listener and starts one asynchronous shutdown. A separate deadline bounds the shutdown
     * even when Kafka cleanup blocks.
     */
    public void exit() {
        if (exiting.compareAndSet(false, true)) {
            LOG.error("Classification Kafka processing failed fatally. Exiting with status 1.");
            var deadline = new Thread(ClassificationKafkaShutdown::enforceExitDeadline, "classification-exit-deadline");
            deadline.setDaemon(true);
            deadline.start();
            var registry = listeners.getIfAvailable();
            var container = registry == null ? null : registry.getListenerContainer(ClassificationBatchListener.ID);
            try {
                if (container != null && container.isRunning()) {
                    container.pause();
                }
            } finally {
                new Thread(() -> stopAndExit(container), "classification-shutdown").start();
            }
        }
    }

    /**
     * Marks the service unavailable, waits for the container within the stop timeout, and exits with
     * status 1 after closing the context.
     */
    private void stopAndExit(MessageListenerContainer container) {
        try {
            AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);
            if (container != null && container.isRunning()) {
                var stopped = new CountDownLatch(1);
                container.stopAbnormally(stopped::countDown);
                if (!stopped.await(CONSUMER_STOP_SECONDS, TimeUnit.SECONDS)) {
                    LOG.warn("Timed out waiting for the classification Kafka listener to stop");
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                SpringApplication.exit(context, () -> 1);
            } finally {
                System.exit(1);
            }
        }
    }

    /** Forces process termination with status 1 if graceful shutdown exceeds its deadline. */
    private static void enforceExitDeadline() {
        try {
            TimeUnit.SECONDS.sleep(PROCESS_EXIT_SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        Runtime.getRuntime().halt(1);
    }
}
