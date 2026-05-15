package com.yafs.ingest.parsing;

import com.yafs.ingest.domain.model.Transaction;
import java.util.List;

public interface TransactionParser {

    String getSupportedFormat();

    List<Transaction> parse(String csvContent);
}