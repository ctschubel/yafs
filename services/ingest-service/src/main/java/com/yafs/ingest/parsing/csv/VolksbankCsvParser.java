package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import org.apache.commons.csv.CSVRecord;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class VolksbankCsvParser extends AbstractCsvParser {

    private static final String FORMAT_NAME = "VOLKSBANK";
    private static final String SOURCE = "Volksbank";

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
            "Buchungsdatum", "Wertstellung", "Status",
            "Zahlungspflichtige*r", "Zahlungsempfänger*in",
            "Verwendungszweck", "Umsatztyp", "IBAN",
            "Betrag (€)", "Gläubiger-ID", "Mandatsreferenz", "Kundenreferenz"
        };
    }

    @Override
    protected Transaction parseRecord(CSVRecord record) {
        String buchungsdatum = record.get("Buchungsdatum");
        String betrag = record.get("Betrag (€)");
        String debtor = record.get("Zahlungspflichtige*r");
        String creditor = record.get("Zahlungsempfänger*in");
        String verwendungszweck = record.get("Verwendungszweck");
        String umsatztyp = record.get("Umsatztyp");

        if (betrag == null || betrag.isEmpty()) {
            return null;
        }

        LocalDate timestamp = parseDate(buchungsdatum, "dd.MM.yy");
        BigDecimal amount = parseAmount(betrag);
        String merchant = extractMerchant(debtor, creditor, umsatztyp);
        String description = parseString(verwendungszweck);

        return createTransaction(timestamp, amount, merchant, description, SOURCE);
    }

    private String extractMerchant(String debtor, String creditor, String umsatztyp) {
        if ("Ausgang".equals(umsatztyp)) {
            return parseString(creditor);
        } else {
            return parseString(debtor);
        }
    }

    public List<Transaction> parse(String csvContent) {
        try {
            return parseLines(csvContent);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Volksbank CSV: " + e.getMessage(), e);
        }
    }
}