package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import com.yafs.ingest.parsing.CsvValidationException;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Parses Volksbank exports that declare the account in each transaction record. */
@ApplicationScoped
public class VolksbankCsvParser extends AbstractCsvParser {
    private static final List<String> REQUIRED_COLUMNS = List.of(
            "IBAN Auftragskonto", "Buchungstag", "Betrag", "Waehrung",
            "Name Zahlungsbeteiligter", "Verwendungszweck");
    private static final DateTimeFormatter BOOKING_DATE = DateTimeFormatter
            .ofPattern("dd.MM.uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    /** {@inheritDoc} */
    @Override
    protected List<String> requiredColumns() {
        return REQUIRED_COLUMNS;
    }

    /** {@inheritDoc} */
    @Override
    protected ExportHeader findHeader(List<CsvRow> rows) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).original().isBlank()) {
                return new ExportHeader(i, null);
            }
        }
        throw new CsvValidationException("CSV header is missing.");
    }

    /** {@inheritDoc} */
    @Override
    protected boolean isInformationRow(CsvRow row, Map<String, Integer> columns) {
        return row.value(columns, "Betrag").isBlank()
                && "Abschluss".equals(row.value(columns, "Buchungstext").strip());
    }

    /** {@inheritDoc} */
    @Override
    protected Transaction parseBooking(CsvRow row, Map<String, Integer> columns, String exportIban) {
        if (!Transaction.CURRENCY.equals(row.value(columns, "Waehrung").strip())) {
            throw row.error("Only EUR bookings are supported.");
        }

        return new Transaction(recordId(row),
                accountIban(row, row.value(columns, "IBAN Auftragskonto")),
                bookingDate(row, row.value(columns, "Buchungstag"), BOOKING_DATE),
                amount(row, row.value(columns, "Betrag")),
                optionalText(row.value(columns, "Name Zahlungsbeteiligter")),
                optionalText(row.value(columns, "Verwendungszweck")));
    }
}
