package com.yafs.ingest.domain.service;

import com.yafs.ingest.domain.model.Transaction;
import com.yafs.ingest.parsing.CsvValidationException;
import com.yafs.ingest.parsing.TransactionParser.ParsedImport;
import com.yafs.ingest.parsing.csv.CsvParserFactory;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import yafs.events.RawTransaction;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Validates CSV imports and waits for Kafka acknowledgements of their transactions. */
@ApplicationScoped
public class IngestionService {
    private final CsvParserFactory parserFactory;
    private final Emitter<Record<String, RawTransaction>> emitter;
    private final long publishTimeoutNanos;

    @Inject
    public IngestionService(CsvParserFactory parserFactory,
                           @Channel("raw-transactions") Emitter<Record<String, RawTransaction>> emitter,
                           @ConfigProperty(name = "yafs.ingest.publish-timeout") Duration publishTimeout) {
        this.parserFactory = parserFactory;
        this.emitter = emitter;
        this.publishTimeoutNanos = publishTimeout.toNanos();
        if (publishTimeoutNanos <= 0) {
            throw new IllegalArgumentException("Ingest publish timeout must be positive.");
        }
    }

    /**
     * Imports a CSV export whose account is declared in the file.
     *
     * @param userId the user that owns the account
     * @param format the bank profile
     * @param csv the UTF-8 export bytes
     * @return the publication status and counts
     * @throws CsvValidationException if the user, format, or CSV is invalid
     */
    public ImportResult ingestCsv(String userId, String format, byte[] csv) {
        if (userId == null || userId.isBlank()) {
            throw new CsvValidationException("X-User-Id is required.");
        }
        ParsedImport parsed = parserFactory.getParser(format).parse(decodeCsv(csv));
        String owner = userId.strip();
        int total = parsed.transactions().size();
        int confirmed = 0;
        long started = System.nanoTime();

        // The HTTP endpoint runs on a worker. Keep at most one send in flight per import.
        for (Transaction tx : parsed.transactions()) {
            long remaining = remainingTime(started);
            if (remaining <= 0) {
                return new ImportResult("kafka_timeout", confirmed, 0, total - confirmed, parsed.ignored());
            }

            RawTransaction event = toAvro(owner, tx);
            CompletionStage<Void> acknowledgement;
            try {
                acknowledgement = emitter.send(Record.of(tx.transactionId(), event));
            } catch (IllegalStateException e) {
                return new ImportResult("kafka_publish_failed", confirmed, 0, total - confirmed, parsed.ignored());
            }

            try {
                acknowledgement.toCompletableFuture().get(Math.max(0, remainingTime(started)), TimeUnit.NANOSECONDS);
                confirmed++;
            } catch (TimeoutException e) {
                return new ImportResult("kafka_timeout", confirmed, 1, total - confirmed - 1, parsed.ignored());
            } catch (ExecutionException | java.util.concurrent.CancellationException e) {
                return new ImportResult("kafka_publish_failed", confirmed, 1, total - confirmed - 1, parsed.ignored());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new ImportResult("kafka_publish_failed", confirmed, 1, total - confirmed - 1, parsed.ignored());
            }
        }

        return new ImportResult("success", confirmed, 0, 0, parsed.ignored());
    }

    private long remainingTime(long started) {
        return publishTimeoutNanos - (System.nanoTime() - started);
    }

    private static String decodeCsv(byte[] csv) {
        if (csv == null || csv.length == 0) {
            throw new CsvValidationException("CSV content is empty.");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(csv)).toString();
        } catch (CharacterCodingException e) {
            throw new CsvValidationException("CSV must be valid UTF-8.");
        }
    }

    private static RawTransaction toAvro(String userId, Transaction tx) {
        return RawTransaction.newBuilder()
                .setTransactionId(tx.transactionId())
                .setUserId(userId)
                .setAccountIban(tx.accountIban())
                .setBookingDate(tx.bookingDate().toString())
                .setAmount(tx.amount().toPlainString())
                .setCurrency(Transaction.CURRENCY)
                .setCounterpartyName(tx.counterpartyName())
                .setPurpose(tx.purpose())
                .build();
    }

    @RegisterForReflection
    public record ImportResult(String status, int confirmed, int unconfirmed, int notAttempted, int ignored) {
        public boolean successful() {
            return "success".equals(status);
        }
    }
}
