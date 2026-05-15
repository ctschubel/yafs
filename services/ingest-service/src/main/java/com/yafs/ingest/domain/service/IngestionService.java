package com.yafs.ingest.domain.service;

import com.yafs.ingest.domain.model.Transaction;
import com.yafs.ingest.parsing.TransactionParser;
import com.yafs.ingest.parsing.csv.CsvParserFactory;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.jboss.logging.Logger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;

//FIXME Tests are missing completely.
@ApplicationScoped
public class IngestionService {

    private static final Logger LOG = Logger.getLogger(IngestionService.class);

    @Inject
    CsvParserFactory parserFactory;

    @Inject
    @Channel("raw-transactions")
    Emitter<yafs.events.RawTransaction> rawTransactionsEmitter;

    public int ingestCsv(String csvContent) {
        LOG.info("Starting CSV ingestion");

        TransactionParser parser = parserFactory.getParser(csvContent);
        List<Transaction> transactions = parser.parse(csvContent);

        LOG.infof("Parsed %d transactions from %s format",
                transactions.size(), parser.getSupportedFormat());

        int count = 0;
        for (Transaction tx : transactions) {
            try {
                yafs.events.RawTransaction avroTransaction = toAvroTransaction(tx);
                rawTransactionsEmitter.send(avroTransaction);
                count++;
            } catch (Exception e) {
                LOG.errorf("Failed to send transaction %s: %s",
                        tx.getTransactionId(), e.getMessage());
            }
        }

        LOG.infof("Successfully ingested %d transactions", count);
        return count;
    }

    private yafs.events.RawTransaction toAvroTransaction(Transaction tx) {
        yafs.events.RawTransaction raw = new yafs.events.RawTransaction();
        raw.setTransactionId(tx.getTransactionId().toString());
        raw.setTimestamp(tx.getTimestamp().toString());
        raw.setAmount(tx.getAmount().toString());
        raw.setCurrency("EUR");
        raw.setMerchant(tx.getMerchant());
        raw.setDescription(tx.getDescription());
        raw.setSource(tx.getSource());
        return raw;
    }
}