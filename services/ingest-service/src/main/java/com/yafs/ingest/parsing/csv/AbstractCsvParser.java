package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public abstract class AbstractCsvParser {

    protected abstract String getFormatName();

    protected abstract String[] getHeaders();

    protected abstract Transaction parseRecord(CSVRecord record);

    protected List<Transaction> parseLines(String csvContent) throws IOException {
        List<Transaction> transactions = new ArrayList<>();

        CSVFormat format = CSVFormat.DEFAULT
                .builder()
                .setDelimiter(';')
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .build();

        try (StringReader reader = new StringReader(csvContent);
             CSVParser parser = format.parse(reader)) {

            for (CSVRecord record : parser) {
                try {
                    Transaction transaction = parseRecord(record);
                    if (transaction != null) {
                        transactions.add(transaction);
                    }
                } catch (Exception e) {
                    System.err.println("Skipping invalid row: " + e.getMessage());
                }
            }
        }

        return transactions;
    }

    protected BigDecimal parseAmount(String value) {
        if (value == null || value.trim().isEmpty()) {
            return BigDecimal.ZERO;
        }
        String cleaned = value.replace(".", "").replace(",", ".");
        return new BigDecimal(cleaned.trim());
    }

    protected LocalDate parseDate(String value, String... patterns) {
        if (value == null || value.trim().isEmpty()) {
            return LocalDate.now();
        }

        for (String pattern : patterns) {
            try {
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern);
                return LocalDate.parse(value.trim(), formatter);
            } catch (Exception ignored) {
            }
        }

        return LocalDate.now();
    }

    protected String parseString(String value) {
        return value != null ? value.trim() : "";
    }

    protected Transaction createTransaction(LocalDate timestamp, BigDecimal amount,
                                            String merchant, String description, String source) {
        Transaction tx = new Transaction();
        tx.setTransactionId(UUID.randomUUID());
        tx.setTimestamp(timestamp);
        tx.setAmount(amount);
        tx.setCurrency("EUR");
        tx.setMerchant(merchant);
        tx.setDescription(description);
        tx.setSource(source);
        return tx;
    }
}