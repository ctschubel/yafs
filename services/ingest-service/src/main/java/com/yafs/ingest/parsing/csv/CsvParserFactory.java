package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.parsing.TransactionParser;

import java.util.List;

public class CsvParserFactory {

    private final List<TransactionParser> parsers;

    public CsvParserFactory(List<TransactionParser> parsers) {
        this.parsers = parsers;
    }

    public TransactionParser getParser(String csvContent) {
        if (csvContent == null || csvContent.isEmpty()) {
            throw new IllegalArgumentException("CSV content is empty");
        }

        String lowerContent = csvContent.toLowerCase();

        for (TransactionParser parser : parsers) {
            if (matchesFormat(lowerContent, parser.getSupportedFormat())) {
                return parser;
            }
        }

        throw new IllegalArgumentException("Unsupported CSV format. Expected DKB or Volksbank format.");
    }

    private boolean matchesFormat(String content, String format) {
        /*
         * FIXME I'm not really sure if that will do as distinction..
         *   We might need to pass the correct format to begin with, or make this check smarter and more strict.
         */
        switch (format.toUpperCase()) {
            case "DKB":
                return content.contains("bezeichnung auftragskonto") ||
                       content.contains("dkb");
            case "VOLKSBANK":
                return content.contains("buchungsdatum") ||
                       content.contains("wertstellung") ||
                       content.contains("volksbank");
            default:
                return false;
        }
    }
}