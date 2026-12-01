package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.parsing.CsvValidationException;
import com.yafs.ingest.parsing.TransactionParser;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CsvParserFactory {
    private final DkbCsvParser dkb;
    private final VolksbankCsvParser volksbank;

    @Inject
    public CsvParserFactory(DkbCsvParser dkb, VolksbankCsvParser volksbank) {
        this.dkb = dkb;
        this.volksbank = volksbank;
    }

    public TransactionParser getParser(String format) {
        if (format == null || format.isBlank()) {
            throw new CsvValidationException("CSV format is required.");
        }

        return switch (format) {
            case "dkb" -> dkb;
            case "voba" -> volksbank;
            default -> throw new CsvValidationException("Unsupported CSV format. Use dkb or voba.");
        };
    }
}
