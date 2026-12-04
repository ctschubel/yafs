package com.yafs.classification.repository.impl;

import com.yafs.classification.domain.TransactionClassifier;
import com.yafs.classification.model.InvalidRawRecord;
import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.repository.TransactionEventCodec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import yafs.events.DeadLetterError;
import yafs.events.DeadLetterHeader;
import yafs.events.DeadLetterOriginal;
import yafs.events.DeadLetterRecord;
import yafs.events.DeadLetterSource;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

final class ClassificationBatch {
    private static final Logger LOG = LoggerFactory.getLogger(ClassificationBatch.class);
    private final TransactionClassifier classifier;
    private final TransactionEventCodec avro;
    private final String consumerGroup;
    private final String enrichedTopic;
    private final String deadLetterTopic;

    ClassificationBatch(TransactionClassifier classifier, TransactionEventCodec avro, String consumerGroup,
                        String enrichedTopic, String deadLetterTopic) {
        this.classifier = classifier;
        this.avro = avro;
        this.consumerGroup = consumerGroup;
        this.enrichedTopic = enrichedTopic;
        this.deadLetterTopic = deadLetterTopic;
    }

    void process(ConsumerRecords<byte[], byte[]> batch, Publisher publisher) {
        for (ConsumerRecord<byte[], byte[]> record : batch) {
            SpecificRecord value;
            String topic;
            try {
                value = enrich(record);
                topic = enrichedTopic;
            } catch (InvalidRawRecord.Error invalid) {
                LOG.warn("Routing {} to DLQ at {}", invalid.reason(), position(record));
                value = deadLetter(record, invalid.reason());
                topic = deadLetterTopic;
            } catch (RuntimeException failure) {
                throw new KafkaProcessingFailure("Processing at " + position(record), failure);
            }
            try {
                publisher.publish(topic, record.key(), avro.encode(topic, value));
            } catch (RuntimeException failure) {
                throw new KafkaProcessingFailure("Publishing to " + topic + " at " + position(record),
                        failure);
            }
        }
    }

    private EnrichedTransaction enrich(ConsumerRecord<byte[], byte[]> record) {
        var classify = classifier.usingCurrentRules();
        RawTransaction raw = avro.decode(record.value());
        EnrichedTransaction enriched = classify.apply(raw);
        if (!Arrays.equals(raw.getTransactionId().getBytes(StandardCharsets.UTF_8), record.key())) {
            throw new InvalidRawRecord.Error(InvalidRawRecord.INVALID_TRANSACTION);
        }
        return enriched;
    }

    private DeadLetterRecord deadLetter(ConsumerRecord<byte[], byte[]> record, InvalidRawRecord reason) {
        List<DeadLetterHeader> headers = new ArrayList<>();
        for (Header header : record.headers()) {
            headers.add(new DeadLetterHeader(header.key(), bytes(header.value())));
        }
        return DeadLetterRecord.newBuilder()
                .setOriginal(new DeadLetterOriginal(bytes(record.key()), bytes(record.value()), headers))
                .setSource(new DeadLetterSource(record.topic(), record.partition(), record.offset()))
                .setConsumerGroup(consumerGroup)
                .setError(new DeadLetterError(reason.name(), reason.description()))
                .build();
    }

    static String position(ConsumerRecord<byte[], byte[]> record) {
        return record.topic() + "-" + record.partition() + " offset " + record.offset();
    }

    private static ByteBuffer bytes(byte[] value) {
        return value == null ? null : ByteBuffer.wrap(value);
    }

    @FunctionalInterface
    interface Publisher {
        void publish(String topic, byte[] key, byte[] value);
    }
}
