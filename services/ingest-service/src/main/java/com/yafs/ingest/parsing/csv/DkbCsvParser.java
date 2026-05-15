package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import org.apache.commons.csv.CSVRecord;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class DkbCsvParser extends AbstractCsvParser {

    private static final String FORMAT_NAME = "DKB";
    private static final String SOURCE = "DKB";

    @Override
    public String getFormatName() {
        return FORMAT_NAME;
    }

    @Override
    protected String[] getHeaders() {
        /*
        * FIXME We only support german formats.. that might be a problem later on,
        *   I guess we need more testdata or better more universal exports.
        */
        return new String[]{
            "Bezeichnung Auftragskonto", "IBAN Auftragskonto", "BIC Auftragskonto",
            "Bankname Auftragskonto", "Buchungstag", "Valutadatum",
            "Name Zahlungsbeteiligter", "IBAN Zahlungsbeteiligter",
            "BIC (SWIFT-Code) Zahlungsbeteiligter", "Buchungstext",
            "Verwendungszweck", "Betrag", "Waehrung", "Saldo nach Buchung",
            "Bemerkung", "Kategorie", "Gekennzeichneter Umsatz",
            "Glaeubiger ID", "Mandatsreferenz"
        };
    }

    @Override
    protected Transaction parseRecord(CSVRecord record) {
        String buchungstag = record.get("Buchungstag");
        String betrag = record.get("Betrag");
        String name = record.get("Name Zahlungsbeteiligter");
        String verwendungszweck = record.get("Verwendungszweck");
        String buchungstext = record.get("Buchungstext");

        if (betrag == null || betrag.isEmpty()) {
            return null;
        }

        LocalDate timestamp = parseDate(buchungstag, "dd.MM.yyyy");
        BigDecimal amount = parseAmount(betrag);
        String merchant = extractMerchant(name, buchungstext);
        String description = parseString(verwendungszweck);

        return createTransaction(timestamp, amount, merchant, description, SOURCE);
    }

    private String extractMerchant(String name, String buchungstext) {
        if (name != null && !name.isEmpty()) {
            return name;
        }
        if (buchungstext != null && !buchungstext.isEmpty()) {
            String[] parts = buchungstext.split(";");
            return parts.length > 0 ? parts[0].trim() : "Unknown";
        }
        return "Unknown";
    }

    public List<Transaction> parse(String csvContent) {
        try {
            return parseLines(csvContent);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse DKB CSV: " + e.getMessage(), e);
        }
    }
}