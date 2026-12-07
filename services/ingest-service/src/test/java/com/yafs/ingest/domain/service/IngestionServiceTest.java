package com.yafs.ingest.domain.service;

import com.yafs.ingest.parsing.CsvValidationException;
import com.yafs.ingest.parsing.csv.CsvParserFactory;
import com.yafs.ingest.parsing.csv.DkbCsvParser;
import com.yafs.ingest.parsing.csv.VolksbankCsvParser;
import io.smallrye.reactive.messaging.kafka.Record;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.junit.jupiter.api.Test;
import yafs.events.RawTransaction;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies validation and Kafka acknowledgement handling for CSV imports. */
class IngestionServiceTest {
    private static final String VOBA_HEADER =
            "IBAN Auftragskonto;Buchungstag;Betrag;Waehrung;Name Zahlungsbeteiligter;Verwendungszweck";
    private static final String ROW = "DE00000000000000000042;15.05.2026;-27,00;EUR;Gegenpartei;Test";
    private static final String DKB_CSV = """
            Buchungsdatum;Betrag (€);Umsatztyp;Zahlungspflichtige*r;Zahlungsempfänger*in;Verwendungszweck;IBAN
            15.05.26;-27,00;Ausgang;;Gegenpartei;Test;DE00000000000000000043
            """;

    @Test
    void rejectsAnInvalidFileBeforeAnySend() {
        var emitter = new TestEmitter(i -> CompletableFuture.completedFuture(null));
        var service = service(emitter, Duration.ofSeconds(1));

        byte[] input = csv(ROW, ROW.replace("-27,00", "Fehler"));
        var error = assertThrows(CsvValidationException.class, () -> service.ingestCsv("test", "voba", input));

        assertEquals(3, error.line());
        assertTrue(emitter.sent.isEmpty());
    }

    @Test
    void rejectsMissingUserAndInvalidUtf8BeforeAnySend() {
        var emitter = new TestEmitter(i -> CompletableFuture.completedFuture(null));
        var service = service(emitter, Duration.ofSeconds(1));

        assertThrows(CsvValidationException.class, () -> service.ingestCsv(null, "voba", csv(ROW)));
        assertThrows(CsvValidationException.class,
                () -> service.ingestCsv("test", "voba", new byte[] {(byte) 0xC3, 0x28}));
        assertTrue(emitter.sent.isEmpty());
    }

    @Test
    void countsConfirmedEventsAndMapsTheNewContract() {
        var emitter = new TestEmitter(i -> CompletableFuture.completedFuture(null));
        var result = service(emitter, Duration.ofSeconds(1)).ingestCsv("test", "voba", csv(ROW));

        assertTrue(result.successful());
        assertEquals(1, result.confirmed());
        assertEquals(0, result.unconfirmed());
        var message = emitter.sent.get(0);
        var event = message.value();
        assertEquals(message.key(), event.getTransactionId());
        assertTrue(event.getTransactionId().matches("[0-9a-f]{64}"));
        assertEquals("test", event.getUserId());
        assertEquals("DE00000000000000000042", event.getAccountIban());
        assertEquals("2026-05-15", event.getBookingDate());
        assertEquals("-27.00", event.getAmount());
        assertEquals("EUR", event.getCurrency());
        assertEquals("Gegenpartei", event.getCounterpartyName());
        assertEquals("Test", event.getPurpose());
    }

    /** Checks that a current DKB export publishes the account from its preamble. */
    @Test
    void importsDkbWithPeriodAndQuotedBlankLine() {
        var emitter = new TestEmitter(i -> CompletableFuture.completedFuture(null));
        var service = service(emitter, Duration.ofSeconds(1));
        byte[] input = ("\uFEFF\"Girokonto\";\"DE00 0000 0000 0000 0000 42\"\r\n"
                + "\"Zeitraum:\";\"01.05.26 - 31.05.26\"\r\n"
                + "\"Kontostand vom 31.05.2026:\";\"0,00 EUR\"\r\n\"\"\r\n"
                + DKB_CSV).getBytes(StandardCharsets.UTF_8);

        assertEquals(new IngestionService.ImportResult("success", 1, 0, 0, 0),
                service.ingestCsv("test", "dkb", input));
        var event = emitter.sent.getFirst().value();
        assertEquals("DE00000000000000000042", event.getAccountIban());
        assertEquals("2026-05-15", event.getBookingDate());
        assertEquals("-27.00", event.getAmount());
        assertEquals("Gegenpartei", event.getCounterpartyName());
    }

    /** Ensures DKB account details are required even when the booking has a counterparty IBAN. */
    @Test
    void rejectsDkbWithoutGirokontoBeforeSending() {
        var emitter = new TestEmitter(i -> CompletableFuture.completedFuture(null));
        var service = service(emitter, Duration.ofSeconds(1));
        for (String preamble : List.of("", "Zeitraum:;Mai 2026\n\"\"\n")) {
            byte[] input = (preamble + DKB_CSV).getBytes(StandardCharsets.UTF_8);
            var error = assertThrows(CsvValidationException.class, () -> service.ingestCsv("test", "dkb", input));
            assertEquals("DKB CSV is missing its Girokonto account declaration.", error.getMessage());
        }
        assertTrue(emitter.sent.isEmpty());
    }

    /** Ensures that an invalid or repeated DKB account declaration prevents publication. */
    @Test
    void rejectsDkbWithInvalidOrRepeatedAccountBeforeSending() {
        var emitter = new TestEmitter(i -> CompletableFuture.completedFuture(null));
        var service = service(emitter, Duration.ofSeconds(1));

        byte[] invalidAccount = ("Girokonto;\n" + DKB_CSV).getBytes(StandardCharsets.UTF_8);
        var invalid = assertThrows(CsvValidationException.class,
                () -> service.ingestCsv("test", "dkb", invalidAccount));
        assertEquals(1, invalid.line());
        assertEquals("Missing or invalid export account IBAN.", invalid.getMessage());

        byte[] repeatedAccount = ("Girokonto;DE00000000000000000042\n".repeat(2) + DKB_CSV)
                .getBytes(StandardCharsets.UTF_8);
        var repeated = assertThrows(CsvValidationException.class,
                () -> service.ingestCsv("test", "dkb", repeatedAccount));
        assertEquals(2, repeated.line());
        assertEquals("DKB CSV contains more than one export account declaration.", repeated.getMessage());
        assertTrue(emitter.sent.isEmpty());
    }

    /** Rejects a bank format that does not match the CSV header. */
    @Test
    void rejectsBothBankExportsUnderTheOtherFormat() {
        var emitter = new TestEmitter(i -> CompletableFuture.completedFuture(null));
        var service = service(emitter, Duration.ofSeconds(1));
        byte[] dkb = ("Girokonto;DE00000000000000000042\n" + DKB_CSV).getBytes(StandardCharsets.UTF_8);

        assertThrows(CsvValidationException.class, () -> service.ingestCsv("test", "dkb", csv(ROW)));
        assertThrows(CsvValidationException.class, () -> service.ingestCsv("test", "voba", dkb));
        assertTrue(emitter.sent.isEmpty());
    }

    @Test
    void stopsWithOneUnconfirmedEventOnTimeout() {
        var pending = new CompletableFuture<Void>();
        var emitter = new TestEmitter(i -> i == 1 ? CompletableFuture.completedFuture(null) : pending);
        var result = service(emitter, Duration.ofMillis(250))
                .ingestCsv("test", "voba", csv(ROW, ROW, ROW));

        assertEquals(new IngestionService.ImportResult("kafka_timeout", 1, 1, 1, 0), result);
        assertEquals(2, emitter.sent.size());
        assertFalse(pending.isDone());
    }

    @Test
    void stopsOnFailedAcknowledgementAndReusesKeysOnRetry() {
        var emitter = new TestEmitter(i -> i == 2
                ? CompletableFuture.failedFuture(new IllegalStateException("simulated send error"))
                : CompletableFuture.completedFuture(null));
        var service = service(emitter, Duration.ofSeconds(1));

        byte[] input = csv(ROW, ROW.replace("15.05.", "16.05."));
        var first = service.ingestCsv("test", "voba", input);
        var retry = service.ingestCsv("test", "voba", input);

        assertEquals(new IngestionService.ImportResult("kafka_publish_failed", 1, 1, 0, 0), first);
        assertEquals(2, retry.confirmed());
        assertEquals(emitter.sent.get(0).key(), emitter.sent.get(2).key());
        assertEquals(emitter.sent.get(1).key(), emitter.sent.get(3).key());
    }

    private static byte[] csv(String... rows) {
        return (VOBA_HEADER + "\n" + String.join("\n", rows)).getBytes(StandardCharsets.UTF_8);
    }

    private static IngestionService service(TestEmitter emitter, Duration deadline) {
        return new IngestionService(new CsvParserFactory(new DkbCsvParser(), new VolksbankCsvParser()),
                emitter, deadline);
    }

    private static final class TestEmitter implements Emitter<Record<String, RawTransaction>> {
        private final List<Record<String, RawTransaction>> sent = new ArrayList<>();
        private final IntFunction<CompletionStage<Void>> acknowledge;

        private TestEmitter(IntFunction<CompletionStage<Void>> acknowledge) {
            this.acknowledge = acknowledge;
        }

        @Override
        public CompletionStage<Void> send(Record<String, RawTransaction> payload) {
            sent.add(payload);
            return acknowledge.apply(sent.size());
        }

        @Override
        public <M extends Message<? extends Record<String, RawTransaction>>> void send(M message) {
            throw new UnsupportedOperationException("Expected a transaction payload.");
        }

        @Override
        public void complete() {}

        @Override
        public void error(Exception e) {
            throw new AssertionError(e);
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public boolean hasRequests() {
            return true;
        }
    }
}
