package com.yafs.persistence.repository.impl;

import static com.yafs.persistence.repository.impl.InvalidEnrichedRecord.Reason.INVALID_TRANSACTION;
import static com.yafs.persistence.repository.impl.InvalidEnrichedRecord.Reason.MISSING_BOOKING_CONTEXT;

import com.yafs.persistence.model.Transaction;
import com.yafs.persistence.model.TransactionKey;
import com.yafs.persistence.repository.TransactionRepository;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import yafs.events.DeadLetterError;
import yafs.events.DeadLetterHeader;
import yafs.events.DeadLetterOriginal;
import yafs.events.DeadLetterRecord;
import yafs.events.DeadLetterSource;
import yafs.events.EnrichedTransaction;

/** Stores one transaction per Kafka record before the container commits its offset. */
public final class EnrichedTransactionListener {
    /** Container ID under which Spring Kafka registers the persistence listener. */
    public static final String ID = "persistence-enriched";

    private static final Logger LOG = LoggerFactory.getLogger(EnrichedTransactionListener.class);
    private static final Pattern BOOKING_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern AMOUNT = Pattern.compile("[+-]?[0-9]+(?:\\.[0-9]+)?");

    private final TransactionRepository repository;
    private final EnrichedEventDeserializer deserializer;
    private final KafkaTemplate<String, DeadLetterRecord> producer;
    private final String consumerGroup;
    private final String deadLetterTopic;

    /**
     * Creates the listener adapter for a persistence consumer group.
     *
     * @param repository synchronous port for committing transactions
     * @param deserializer codec for the original Kafka value
     * @param producer Kafka producer for dead-letter records
     * @param consumerGroup source group recorded in dead letters
     * @param deadLetterTopic topic receiving permanently invalid records
     */
    public EnrichedTransactionListener(TransactionRepository repository, EnrichedEventDeserializer deserializer,
            KafkaTemplate<String, DeadLetterRecord> producer, String consumerGroup, String deadLetterTopic) {
        this.repository = repository;
        this.deserializer = deserializer;
        this.producer = producer;
        this.consumerGroup = consumerGroup;
        this.deadLetterTopic = deadLetterTopic;
    }

    /**
     * Stores a valid transaction or publishes an invalid input to the dead-letter topic before acknowledging it.
     *
     * @param record original source record and position
     * @throws RuntimeException if deserialization infrastructure, database commit, or dead-letter publishing fails
     */
    @KafkaListener(id = ID, topics = "${yafs.persistence.kafka.enriched-topic}",
            groupId = "${yafs.persistence.kafka.consumer-group}")
    public void onRecord(ConsumerRecord<byte[], byte[]> record) {
        Transaction transaction;
        try {
            transaction = toTransaction(record);
        } catch (InvalidEnrichedRecord invalid) {
            publishDeadLetter(record, invalid.reason());
            return;
        }

        // Spring's repository transaction commits before insertIfAbsent returns, including on conflict.
        repository.insertIfAbsent(transaction);
    }

    /**
     * Converts the current Avro projection to a validated transaction with its first processing time.
     *
     * @param record source record including the original Kafka key
     * @return a transaction ready to insert
     * @throws InvalidEnrichedRecord if the encoded event or transaction violates the contract
     */
    private Transaction toTransaction(ConsumerRecord<byte[], byte[]> record) {
        EnrichedTransaction event = deserializer.read(record.topic(), record.headers(), record.value());
        String userId = event.getUserId();
        String accountIban = event.getAccountIban();
        if (userId == null || userId.isBlank() || accountIban == null || accountIban.isBlank()) {
            throw new InvalidEnrichedRecord(MISSING_BOOKING_CONTEXT);
        }
        if (!userId.equals(userId.strip())) {
            throw new InvalidEnrichedRecord(INVALID_TRANSACTION);
        }

        String bookingDate = event.getBookingDate();
        String amount = event.getAmount();
        try {
            var key = new TransactionKey(userId, accountIban, event.getTransactionId());
            if (!Arrays.equals(record.key(), key.transactionId().getBytes(StandardCharsets.UTF_8))
                    || bookingDate == null || !BOOKING_DATE.matcher(bookingDate).matches()
                    || amount == null || !AMOUNT.matcher(amount).matches()) {
                throw new InvalidEnrichedRecord(INVALID_TRANSACTION);
            }
            return new Transaction(key, LocalDate.parse(bookingDate), new BigDecimal(amount), event.getCurrency(),
                    event.getCounterpartyName(), event.getPurpose(), event.getMerchantNormalized(), event.getCategory(),
                    event.getIsRecurring(), event.getClassificationConfigVersion(), event.getClassificationRuleId(),
                    Instant.now());
        } catch (IllegalArgumentException | DateTimeParseException invalid) {
            throw new InvalidEnrichedRecord(INVALID_TRANSACTION);
        }
    }

    /**
     * Publishes the original source record and waits for Kafka's acknowledgment.
     *
     * @param record original Kafka input
     * @param reason stable contract reason for rejection
     * @throws IllegalStateException if the send is interrupted or not acknowledged
     */
    private void publishDeadLetter(ConsumerRecord<byte[], byte[]> record, InvalidEnrichedRecord.Reason reason) {
        List<DeadLetterHeader> headers = new ArrayList<>();
        for (Header header : record.headers()) {
            headers.add(new DeadLetterHeader(header.key(), bytes(header.value())));
        }
        var source = new DeadLetterSource(record.topic(), record.partition(), record.offset());
        var deadLetter = new DeadLetterRecord(new DeadLetterOriginal(bytes(record.key()), bytes(record.value()),
                headers), source, consumerGroup, new DeadLetterError(reason.name(), reason.description()));
        String sourcePosition = record.topic() + ":" + record.partition() + ":" + record.offset();
        try {
            producer.send(deadLetterTopic, sourcePosition, deadLetter).get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for Kafka to confirm the dead letter", interrupted);
        } catch (ExecutionException unavailable) {
            throw new IllegalStateException("Kafka could not confirm the dead letter", unavailable.getCause());
        }
        LOG.warn("Published persistence dead letter {} for {}", reason, sourcePosition);
    }

    /**
     * Wraps Kafka bytes without changing their null state.
     *
     * @param value original Kafka key, payload, or header value
     * @return the corresponding Avro bytes or null
     */
    private static ByteBuffer bytes(byte[] value) {
        return value == null ? null : ByteBuffer.wrap(value);
    }
}
