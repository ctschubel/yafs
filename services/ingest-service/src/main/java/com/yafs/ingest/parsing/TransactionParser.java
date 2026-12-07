package com.yafs.ingest.parsing;

import com.yafs.ingest.domain.model.Transaction;

import java.util.List;

/** Validates and maps a bank CSV export to transactions for a single account. */
public interface TransactionParser {

    /**
     * Parses a CSV export whose account is declared in the file.
     *
     * @param csvContent the decoded CSV content
     * @return the validated transactions and ignored information row count
     * @throws CsvValidationException if the file or account declaration is invalid
     */
    ParsedImport parse(String csvContent);

    record ParsedImport(List<Transaction> transactions, int ignored) {
        public ParsedImport {
            transactions = List.copyOf(transactions);
        }
    }
}
