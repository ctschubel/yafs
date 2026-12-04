package com.yafs.classification.repository.impl;

import com.yafs.classification.domain.TransactionClassifier;
import com.yafs.classification.model.InvalidRawRecord;
import com.yafs.classification.model.KafkaProcessingFailure;
import com.yafs.classification.repository.KafkaRecordProducer;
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
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import yafs.events.DeadLetterError;
import yafs.events.DeadLetterHeader;
import yafs.events.DeadLetterOriginal;
import yafs.events.DeadLetterRecord;
import yafs.events.DeadLetterSource;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

/**
 * Classifies raw Kafka records and confirms the batch only after all enriched or dead-letter outputs are
 * acknowledged.
 */
public final class ClassificationBatchListener {
    /** Listener container ID used to associate consumer events with classification. */
    public static final String ID = "classification-batch";
    private static final Logger LOG = LoggerFactory.getLogger(ClassificationBatchListener.class);
    private final TransactionClassifier classifier;
    private final TransactionEventCodec avro;
    private final KafkaRecordProducer producer;
    private final String consumerGroup;
    private final String enrichedTopic;
    private final String deadLetterTopic;

    /**
     * Creates the transport adapter for one classification listener.
     *
     * @param classifier classifier for individual bookings
     * @param avro codec for input and output events
     * @param producer publisher that returns after acknowledgment
     * @param consumerGroup source consumer group for dead-letter records
     * @param enrichedTopic topic that receives valid bookings
     * @param deadLetterTopic topic that receives invalid records
     */
    public ClassificationBatchListener(TransactionClassifier classifier, TransactionEventCodec avro,
                                       KafkaRecordProducer producer, String consumerGroup,
                                       String enrichedTopic, String deadLetterTopic) {
        this.classifier = classifier;
        this.avro = avro;
        this.producer = producer;
        this.consumerGroup = consumerGroup;
        this.enrichedTopic = enrichedTopic;
        this.deadLetterTopic = deadLetterTopic;
    }

    /**
     * Processes records in the order received, publishes one output per record, and acknowledges the
     * complete batch once all outputs succeed.
     *
     * @param batch records returned by a Kafka poll
     * @param acknowledgment handle for the synchronous acknowledgment of the batch
     * @throws KafkaProcessingFailure if processing or publishing fails
     */
    @KafkaListener(id = ID, topics = "${yafs.classification.kafka.raw-topic}",
            groupId = "${yafs.classification.kafka.consumer-group}")
    public void onBatch(ConsumerRecords<byte[], byte[]> batch, Acknowledgment acknowledgment) {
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
                producer.publish(topic, record.key(), avro.encode(topic, value));
            } catch (KafkaProcessingFailure.Retryable unavailable) {
                throw unavailable;
            } catch (RuntimeException failure) {
                throw new KafkaProcessingFailure("Publishing to " + topic + " at " + position(record),
                        failure);
            }
        }
        acknowledgment.acknowledge();
    }

    /**
     * Captures the rule snapshot before decoding, classifies the booking, and checks its Kafka key against
     * its transaction ID.
     */
    private EnrichedTransaction enrich(ConsumerRecord<byte[], byte[]> record) {
        var classify = classifier.usingCurrentRules();
        RawTransaction raw = avro.decode(record.value());
        EnrichedTransaction enriched = classify.apply(raw);
        if (!Arrays.equals(raw.getTransactionId().getBytes(StandardCharsets.UTF_8), record.key())) {
            throw new InvalidRawRecord.Error(InvalidRawRecord.INVALID_TRANSACTION);
        }
        return enriched;
    }

    /** Captures the original key, payload, headers, source position, and reason for rejection. */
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

    /** Formats the Kafka topic, partition, and offset for diagnostics. */
    private static String position(ConsumerRecord<byte[], byte[]> record) {
        return record.topic() + "-" + record.partition() + " offset " + record.offset();
    }

    /** Wraps optional Kafka bytes for the Avro event while preserving null values. */
    private static ByteBuffer bytes(byte[] value) {
        return value == null ? null : ByteBuffer.wrap(value);
    }
}
