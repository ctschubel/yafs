package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import com.yafs.ingest.parsing.CsvValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies dates, directions, and account mapping for DKB exports. */
class DkbCsvParserTest {

    private static final String PREAMBLE = "\uFEFFGirokonto;DE00000000000000000042\r\n"
            + "\r\nKontostand vom 15.05.2026;0,00\r\n\r\n";

    private DkbCsvParser parser;

    @BeforeEach
    void setUp() {
        parser = new DkbCsvParser();
    }

    @Test
    void parse_validCsv_returnsTransactions() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "15.05.26";"15.05.26";"Gebucht";"Erika Mustermann";"CITY AUTHORITY";"Dog License";"Ausgang";"DE00000000000000000000";"-27";"DE61HLG00000021666";"HLG-1234567";""
            "04.05.26";"04.05.26";"Gebucht";"Max Mustermann";"Erika Mustermann und Max Mustermann";"Rent, Electricity, Internet";"Ausgang";"DE00000000000000000001";"-1.400";"";"";""
            """;

        List<Transaction> transactions = parser.parse(PREAMBLE + csv).transactions();

        assertEquals(2, transactions.size());

        Transaction first = transactions.get(0);
        assertEquals("DE00000000000000000042", first.accountIban());
        assertEquals("CITY AUTHORITY", first.counterpartyName()); // Ausgang = creditor
        assertEquals(new BigDecimal("-27"), first.amount());
        assertEquals(LocalDate.of(2026, 5, 15), first.bookingDate());
    }

    @Test
    void parse_outgoingTransaction_usesCreditorAsMerchant() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "04.05.26";"04.05.26";"Gebucht";"Max Mustermann";"Erika Mustermann und Max Mustermann";"Rent";"Ausgang";"DE00000000000000000001";"-1.400";"";"";""
            """;

        List<Transaction> transactions = parser.parse(PREAMBLE + csv).transactions();

        assertEquals(1, transactions.size());
        assertEquals("Erika Mustermann und Max Mustermann", transactions.get(0).counterpartyName());
    }

    @Test
    void parse_incomingTransaction_usesDebtorAsMerchant() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "04.05.26";"04.05.26";"Gebucht";"Max Mustermann";"Max Mustermann";"Wedding";"Eingang";"DE00000000000000000002";"300";"";"";""
            """;

        List<Transaction> transactions = parser.parse(PREAMBLE + csv).transactions();

        assertEquals(1, transactions.size());
        assertEquals("Max Mustermann", transactions.get(0).counterpartyName());
    }

    @Test
    void parse_multipleTransactions_parsesAll() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "01.04.26";"01.04.26";"Gebucht";"Max Mustermann";"Mustermann,Max";"Rent";"Eingang";"DE00000000000000000002";"1.400";"";"";""
            "01.04.26";"01.04.26";"Gebucht";"Max Mustermann";"Max Mustermann";"Wedding";"Eingang";"DE00000000000000000002";"300";"";"";""
            "01.04.26";"01.04.26";"Gebucht";"Max Mustermann";"Max Mustermann";"Savings Contract";"Eingang";"DE00000000000000000002";"201,5";"";"";""
            """;

        List<Transaction> transactions = parser.parse(PREAMBLE + csv).transactions();

        assertEquals(3, transactions.size());
        assertEquals(new BigDecimal("1400"), transactions.get(0).amount());
        assertEquals(new BigDecimal("300"), transactions.get(1).amount());
        assertEquals(new BigDecimal("201.5"), transactions.get(2).amount());
    }

    @Test
    void parse_positiveAmount_incomeTransaction() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "27.04.26";"27.04.26";"Gebucht";"Example Company GmbH";"Max Mustermann";"Monthly Salary";"Eingang";"DE00000000000000000002";"3000";"";"";""
            """;

        List<Transaction> transactions = parser.parse(PREAMBLE + csv).transactions();

        assertEquals(1, transactions.size());
        assertEquals(new BigDecimal("3000"), transactions.get(0).amount());
        assertEquals("Example Company GmbH", transactions.get(0).counterpartyName());
    }

    @Test
    void parse_emptyAmount_rejectsFile() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "01.04.26";"01.04.26";"Gebucht";"Max Mustermann";"Max Mustermann";"Statement";"Eingang";"DE00000000000000000002";"";"";"";""
            "04.05.26";"04.05.26";"Gebucht";"Max Mustermann";"Erika Mustermann und Max Mustermann";"Rent";"Ausgang";"DE00000000000000000001";"-1.400";"";"";""
            """;

        var error = assertThrows(CsvValidationException.class, () -> parser.parse(PREAMBLE + csv));
        assertEquals(6, error.line());
    }

    @Test
    void parse_allFieldsPopulated() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "15.05.26";"15.05.26";"Gebucht";"Erika Mustermann";"CITY AUTHORITY";"Dog License 123456";"Ausgang";"DE00000000000000000000";"-27";"DE61HLG00000021666";"HLG-1234567";"REF001"
            """;

        List<Transaction> transactions = parser.parse(PREAMBLE + csv).transactions();

        assertEquals(1, transactions.size());
        Transaction tx = transactions.get(0);
        assertNotNull(tx.transactionId());
        assertEquals(LocalDate.of(2026, 5, 15), tx.bookingDate());
        assertEquals(new BigDecimal("-27"), tx.amount());
        assertEquals("CITY AUTHORITY", tx.counterpartyName()); // Ausgang = creditor
        assertEquals("Dog License 123456", tx.purpose());
    }

    @Test
    void parse_dateFormatDdMmYy() {
        String csv = """
            "Buchungsdatum";"Wertstellung";"Status";"Zahlungspflichtige*r";"Zahlungsempfänger*in";"Verwendungszweck";"Umsatztyp";"IBAN";"Betrag (€)";"Gläubiger-ID";"Mandatsreferenz";"Kundenreferenz"
            "15.05.26";"15.05.26";"Gebucht";"Max Mustermann";"Max Mustermann";"Test";"Eingang";"DE00000000000000000000";"100";"";"";""
            "25.02.26";"25.02.26";"Gebucht";"Max Mustermann";"Max Mustermann";"Test";"Ausgang";"DE00000000000000000000";"-50";"";"";""
            """;

        List<Transaction> transactions = parser.parse(PREAMBLE + csv).transactions();

        assertEquals(2, transactions.size());
        assertEquals(LocalDate.of(2026, 5, 15), transactions.get(0).bookingDate());
        assertEquals(LocalDate.of(2026, 2, 25), transactions.get(1).bookingDate());
    }
}
