package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.parsing.CsvValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies shared CSV validation and the hash of the unmodified transaction record. */
class CsvValidationTest {
    private static final String VOBA_HEADER =
            "IBAN Auftragskonto;Buchungstag;Betrag;Waehrung;Name Zahlungsbeteiligter;Verwendungszweck";
    private static final String VOBA_RECORD =
            "DE00000000000000000042;15.05.2026;-27,00;EUR;Beispiel;DKB Transfer";
    private static final String DKB_HEADER = "Girokonto;DE00000000000000000042\n\n"
            + "Buchungsdatum;Betrag (€);Umsatztyp;Zahlungspflichtige*r;Zahlungsempfänger*in;Verwendungszweck\n";

    @Test
    void rejectsInvalidDateEvenAfterValidBooking() {
        var error = assertThrows(CsvValidationException.class, () -> new VolksbankCsvParser()
                .parse(VOBA_HEADER + "\n" + VOBA_RECORD + "\n" + VOBA_RECORD.replace("15.05.", "31.02.")));
        assertEquals(3, error.line());
        assertEquals("Invalid booking date.", error.getMessage());
    }

    @Test
    void rejectsMixedAccountsAndOtherCurrencies() {
        VolksbankCsvParser parser = new VolksbankCsvParser();
        assertThrows(CsvValidationException.class,
                () -> parser.parse(VOBA_HEADER + "\n" + VOBA_RECORD.replace("EUR", "USD")));
        var error = assertThrows(CsvValidationException.class, () -> parser.parse(VOBA_HEADER + "\n" + VOBA_RECORD
                + "\n" + VOBA_RECORD.replace("000042;", "000043;")));
        assertEquals(3, error.line());
        assertTrue(error.getMessage().contains("more than one export account"));
    }

    @Test
    void rejectsMissingColumnsMalformedRowsAndFilesWithoutBookings() {
        VolksbankCsvParser parser = new VolksbankCsvParser();
        assertThrows(CsvValidationException.class, () -> parser.parse("Buchungstag;Betrag\n15.05.2026;27"));
        assertThrows(CsvValidationException.class, () -> parser.parse(VOBA_HEADER + "\n" + VOBA_RECORD + ";extra"));
        assertThrows(CsvValidationException.class, () -> parser.parse(VOBA_HEADER + "\n\n"));
        assertThrows(CsvValidationException.class, () -> parser.parse(VOBA_HEADER + "\n" + VOBA_RECORD + "\n\"truncated"));
    }

    @Test
    void acceptsZeroAndRejectsUnknownDirectionsAndSignConflicts() {
        var parser = new DkbCsvParser();
        assertEquals(BigDecimal.ZERO,
                parser.parse(DKB_HEADER + "15.05.26;0;Eingang;Sender;Empfänger;DKB Transfer")
                        .transactions().get(0).amount());
        assertThrows(CsvValidationException.class,
                () -> parser.parse(DKB_HEADER + "15.05.26;-1;Eingang;Sender;Empfänger;Text"));
        assertThrows(CsvValidationException.class,
                () -> parser.parse(DKB_HEADER + "15.05.26;1;Ausgang;Sender;Empfänger;Text"));
        assertThrows(CsvValidationException.class,
                () -> parser.parse(DKB_HEADER + "15.05.26;1;Andere;Sender;Empfänger;Text"));
        assertThrows(CsvValidationException.class,
                () -> parser.parse(DKB_HEADER.replace("Girokonto;DE00000000000000000042\n\n", "")
                        + "15.05.26;1;Eingang;Sender;Empfänger;Text"));
    }

    @Test
    void hashesOriginalMultilineTextIndependentlyOfRecordPosition() {
        String row = "DE00000000000000000042;15.05.2026;-27,00;EUR;Beispiel;\"Miete; Mai\nmit \"\"Zitat\"\"\"";
        var parser = new VolksbankCsvParser();
        var first = parser.parse(VOBA_HEADER + "\n" + row).transactions().get(0);
        var later = parser.parse("\uFEFF" + VOBA_HEADER + "\r\n\r\n" + VOBA_RECORD + "\r\n" + row + "\r\n")
                .transactions().get(1);
        assertEquals("Miete; Mai\nmit \"Zitat\"", first.purpose());
        assertEquals("6f4bcea682a5f46a3fde599a7fcb971513d2f84085c606abb9ac3e1b44939beb", first.transactionId());
        assertEquals(first.transactionId(), later.transactionId());
        assertNotEquals(first.transactionId(), parser.parse(VOBA_HEADER + "\n" + row.replace("; Mai", ";  Mai"))
                .transactions().get(0).transactionId());
    }
}
