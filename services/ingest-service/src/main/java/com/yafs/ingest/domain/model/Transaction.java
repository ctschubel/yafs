package com.yafs.ingest.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Transaction(
        String transactionId,
        String accountIban,
        LocalDate bookingDate,
        BigDecimal amount,
        String counterpartyName,
        String purpose) {

    public static final String CURRENCY = "EUR";
}
