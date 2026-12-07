package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import com.yafs.ingest.parsing.CsvValidationException;
import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Parses DKB exports whose preamble declares the account IBAN. */
@ApplicationScoped
public class DkbCsvParser extends AbstractCsvParser {
    private static final List<String> REQUIRED_COLUMNS = List.of(
            "Buchungsdatum", "Betrag (€)", "Umsatztyp",
            "Zahlungspflichtige*r", "Zahlungsempfänger*in", "Verwendungszweck");
    private static final DateTimeFormatter BOOKING_DATE = new DateTimeFormatterBuilder()
            .appendPattern("dd.MM.")
            .appendValueReduced(ChronoField.YEAR, 2, 2, 2000)
            .toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    /** {@inheritDoc} */
    @Override
    protected List<String> requiredColumns() {
        return REQUIRED_COLUMNS;
    }

    /** {@inheritDoc} */
    @Override
    protected ExportHeader findHeader(List<CsvRow> rows) {
        String accountIban = null;
        for (int i = 0; i < rows.size(); i++) {
            CsvRow row = rows.get(i);
            if (row.record().size() == 1 && row.record().get(0).isBlank()) {
                continue;
            }
            String label = row.record().get(0).strip();
            if (row.record().size() == 2 && "Girokonto".equals(label)) {
                if (accountIban != null) {
                    throw row.error("DKB CSV contains more than one export account declaration.");
                }
                accountIban = accountIban(row, row.record().get(1));
                continue;
            }
            if (row.record().size() == 2
                    && ("Zeitraum:".equals(label) || label.startsWith("Kontostand vom "))) {
                continue;
            }
            if (accountIban == null) {
                throw row.error("DKB CSV is missing its Girokonto account declaration.");
            }
            return new ExportHeader(i, accountIban);
        }
        throw new CsvValidationException("CSV header is missing.");
    }

    /** {@inheritDoc} */
    @Override
    protected Transaction parseBooking(CsvRow row, Map<String, Integer> columns, String exportIban) {
        BigDecimal amount = amount(row, row.value(columns, "Betrag (€)"));
        String type = row.value(columns, "Umsatztyp").strip();
        String counterparty = switch (type) {
            case "Eingang" -> row.value(columns, "Zahlungspflichtige*r");
            case "Ausgang" -> row.value(columns, "Zahlungsempfänger*in");
            default -> throw row.error("Unsupported DKB booking direction.");
        };
        if (("Eingang".equals(type) && amount.signum() < 0)
                || ("Ausgang".equals(type) && amount.signum() > 0)) {
            throw row.error("DKB booking direction conflicts with amount.");
        }
        return new Transaction(recordId(row), exportIban,
                bookingDate(row, row.value(columns, "Buchungsdatum"), BOOKING_DATE),
                amount, optionalText(counterparty),
                optionalText(row.value(columns, "Verwendungszweck")));
    }
}
