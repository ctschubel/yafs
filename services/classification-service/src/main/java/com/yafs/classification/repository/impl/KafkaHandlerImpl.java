package com.yafs.classification.repository.impl;

import com.yafs.classification.domain.TransactionClassifier;
import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.model.KafkaTopics;
import com.yafs.classification.repository.KafkaHandler;
import com.yafs.classification.repository.KafkaRecordConsumer;
import com.yafs.classification.repository.KafkaRecordProducer;
import com.yafs.classification.repository.TransactionEventCodec;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class KafkaHandlerImpl implements KafkaHandler {
    private final TransactionClassifier classifier;
    private final KafkaTopics topics;
    private final Supplier<TransactionEventCodec> codecs;
    private final Supplier<KafkaRecordConsumer> consumers;
    private final Supplier<KafkaRecordProducer> producers;

    public KafkaHandlerImpl(TransactionClassifier classifier, KafkaTopics topics,
                            Supplier<TransactionEventCodec> codecs, Supplier<KafkaRecordConsumer> consumers,
                            Supplier<KafkaRecordProducer> producers) {
        this.classifier = classifier;
        this.topics = topics;
        this.codecs = codecs;
        this.consumers = consumers;
        this.producers = producers;
    }

    @Override
    public void run(BooleanSupplier active) {
        try (var codec = codecs.get(); var consumer = consumers.get(); var producer = producers.get()) {
            var batch = new ClassificationBatch(classifier, codec, topics.consumerGroup(),
                    topics.enriched(), topics.deadLetter());
            consumer.consumeBatches(topics.raw(), active, records -> batch.process(records, producer::publish));
        } catch (KafkaProcessingFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new KafkaProcessingFailure("Kafka client for " + topics.raw(), failure);
        }
    }
}
