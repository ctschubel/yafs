package com.yafs.classification.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.yafs.classification.model.KafkaProcessingFailure;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class KafkaConsumerLifecycleTest {
    @Test
    void springStartsTheHandlerOnItsOwnThreadAndWaitsForItToStop() throws InterruptedException {
        var started = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        var worker = new AtomicReference<Thread>();
        var failure = new AtomicReference<KafkaProcessingFailure>();
        var lifecycle = new KafkaConsumerLifecycle(active -> {
            worker.set(Thread.currentThread());
            started.countDown();
            while (active.getAsBoolean()) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
            stopped.countDown();
        }, failure::set);

        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(KafkaConsumerLifecycle.class, () -> lifecycle);
            context.refresh();

            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(worker.get()).isNotSameAs(Thread.currentThread());
            assertThat(lifecycle.isRunning()).isTrue();
        }

        assertThat(stopped.getCount()).isZero();
        assertThat(lifecycle.isRunning()).isFalse();
        assertThat(failure.get()).isNull();
    }

    @Test
    void aFatalFailureCanCloseTheContextFromTheWorker() throws InterruptedException {
        var failNow = new CountDownLatch(1);
        var closed = new CountDownLatch(1);
        var reported = new AtomicReference<KafkaProcessingFailure>();
        var expected = new KafkaProcessingFailure("Processing Kafka batch", new IllegalStateException());

        try (var context = new AnnotationConfigApplicationContext()) {
            var lifecycle = new KafkaConsumerLifecycle(active -> {
                try {
                    if (!failNow.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Test did not trigger a failure");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                throw expected;
            }, failure -> {
                reported.set(failure);
                context.close();
                closed.countDown();
            });
            context.registerBean(KafkaConsumerLifecycle.class, () -> lifecycle);
            context.refresh();
            failNow.countDown();

            assertThat(closed.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(reported.get()).isSameAs(expected);
            assertThat(lifecycle.isRunning()).isFalse();
            assertThat(context.isActive()).isFalse();
        }
    }
}
