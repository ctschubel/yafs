package com.yafs.ingest.parsing;

import com.yafs.ingest.domain.model.Transaction;

import java.util.List;

public interface TransactionParser {

    ParsedImport parse(String csvContent);

    record ParsedImport(List<Transaction> transactions, int ignored) {
        public ParsedImport {
            transactions = List.copyOf(transactions);
        }
    }
}
