package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies amounts, booking fields, and information rows for Volksbank exports. */
class VolksbankCsvParserTest {

    private VolksbankCsvParser parser;

    @BeforeEach
    void setUp() {
        parser = new VolksbankCsvParser();
    }

    @Test
    void parse_validCsv_returnsTransactions() {
        String csv = """
            Bezeichnung Auftragskonto;IBAN Auftragskonto;BIC Auftragskonto;Bankname Auftragskonto;Buchungstag;Valutadatum;Name Zahlungsbeteiligter;IBAN Zahlungsbeteiligter;BIC (SWIFT-Code) Zahlungsbeteiligter;Buchungstext;Verwendungszweck;Betrag;Waehrung;Saldo nach Buchung;Bemerkung;Kategorie;Gekennzeichneter Umsatz;Glaeubiger ID;Mandatsreferenz
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;30.04.2026;30.04.2026;EXAMPLE SHOP GMBH;;;Basislastschrift;Test Payment;-24,99;EUR;2303,13;;Amazon;;;
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;27.04.2026;27.04.2026;EXAMPLE COMPANY GMBH;;;Lohn/Gehalt/Rente;Monthly Salary;2913,17;EUR;3020,90;;Lohn & Gehalt;;;
            """;

        List<Transaction> transactions = parser.parse(csv).transactions();

        assertEquals(2, transactions.size());

        Transaction first = transactions.get(0);
        assertEquals("EXAMPLE SHOP GMBH", first.counterpartyName());
        assertEquals(new BigDecimal("-24.99"), first.amount());
        assertEquals(LocalDate.of(2026, 4, 30), first.bookingDate());
        assertEquals("Test Payment", first.purpose());
    }

    @Test
    void parse_multipleTransactions_parsesAll() {
        String csv = """
            Bezeichnung Auftragskonto;IBAN Auftragskonto;BIC Auftragskonto;Bankname Auftragskonto;Buchungstag;Valutadatum;Name Zahlungsbeteiligter;IBAN Zahlungsbeteiligter;BIC (SWIFT-Code) Zahlungsbeteiligter;Buchungstext;Verwendungszweck;Betrag;Waehrung;Saldo nach Buchung;Bemerkung;Kategorie;Gekennzeichneter Umsatz;Glaeubiger ID;Mandatsreferenz
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;01.04.2026;01.04.2026;Max Mustermann;;;Dauerauftragsbelast.;Rent;-1400,00;EUR;1241,73;;Übertrag;;;
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;15.04.2026;15.04.2026;EXAMPLE SALON;;;Kartenzahlung girocard;Haircut;-50,00;EUR;1191,73;;Sonstige Girocardzahlungen;;;
            """;

        List<Transaction> transactions = parser.parse(csv).transactions();

        assertEquals(2, transactions.size());
        assertEquals(new BigDecimal("-1400.00"), transactions.get(0).amount());
        assertEquals(new BigDecimal("-50.00"), transactions.get(1).amount());
    }

    @Test
    void parse_positiveAmount_incomeTransaction() {
        String csv = """
            Bezeichnung Auftragskonto;IBAN Auftragskonto;BIC Auftragskonto;Bankname Auftragskonto;Buchungstag;Valutadatum;Name Zahlungsbeteiligter;IBAN Zahlungsbeteiligter;BIC (SWIFT-Code) Zahlungsbeteiligter;Buchungstext;Verwendungszweck;Betrag;Waehrung;Saldo nach Buchung;Bemerkung;Kategorie;Gekennzeichneter Umsatz;Glaeubiger ID;Mandatsreferenz
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;27.04.2026;27.04.2026;EXAMPLE COMPANY GMBH;;;Lohn/Gehalt/Rente;Salary;3000,00;EUR;5000,00;;Lohn & Gehalt;;;
            """;

        List<Transaction> transactions = parser.parse(csv).transactions();

        assertEquals(1, transactions.size());
        assertEquals(new BigDecimal("3000.00"), transactions.get(0).amount());
    }

    @Test
    void parse_merchantExtractedFromNameField() {
        String csv = """
            Bezeichnung Auftragskonto;IBAN Auftragskonto;BIC Auftragskonto;Bankname Auftragskonto;Buchungstag;Valutadatum;Name Zahlungsbeteiligter;IBAN Zahlungsbeteiligter;BIC (SWIFT-Code) Zahlungsbeteiligter;Buchungstext;Verwendungszweck;Betrag;Waehrung;Saldo nach Buchung;Bemerkung;Kategorie;Gekennzeichneter Umsatz;Glaeubiger ID;Mandatsreferenz
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;01.04.2026;01.04.2026;Max Mustermann;;;Dauerauftragsbelast.;Monthly Rent;-1400,00;EUR;1000,00;;Übertrag;;;
            """;

        List<Transaction> transactions = parser.parse(csv).transactions();

        assertEquals("Max Mustermann", transactions.get(0).counterpartyName());
    }

    @Test
    void parse_explicitAbschluss_isCountedAsInformation() {
        String csv = """
            Bezeichnung Auftragskonto;IBAN Auftragskonto;BIC Auftragskonto;Bankname Auftragskonto;Buchungstag;Valutadatum;Name Zahlungsbeteiligter;IBAN Zahlungsbeteiligter;BIC (SWIFT-Code) Zahlungsbeteiligter;Buchungstext;Verwendungszweck;Betrag;Waehrung;Saldo nach Buchung;Bemerkung;Kategorie;Gekennzeichneter Umsatz;Glaeubiger ID;Mandatsreferenz
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;01.04.2026;01.04.2026;;;;Abschluss;Statement;;EUR;1000,00;;Depot- & Kontoführung;;;
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;02.04.2026;02.04.2026;Max Mustermann;;;Dauerauftragsbelast.;Rent;-50,00;EUR;950,00;;Übertrag;;;
            """;

        var result = parser.parse(csv);
        assertEquals(1, result.ignored());
        List<Transaction> transactions = result.transactions();

        assertEquals(1, transactions.size());
        assertEquals(new BigDecimal("-50.00"), transactions.get(0).amount());
    }

    @Test
    void parse_allFieldsPopulated() {
        String csv = """
            Bezeichnung Auftragskonto;IBAN Auftragskonto;BIC Auftragskonto;Bankname Auftragskonto;Buchungstag;Valutadatum;Name Zahlungsbeteiligter;IBAN Zahlungsbeteiligter;BIC (SWIFT-Code) Zahlungsbeteiligter;Buchungstext;Verwendungszweck;Betrag;Waehrung;Saldo nach Buchung;Bemerkung;Kategorie;Gekennzeichneter Umsatz;Glaeubiger ID;Mandatsreferenz
            Test Konto;DE00000000000000000000;GENERICXXX;TESTBANK;15.04.2026;15.04.2026;EXAMPLE SHOP GMBH;DE00000000000000000000;GENERICXXX;Kartenzahlung;Test Description;-99,99;EUR;500,00;Remark;Shopping;;DE94ZZZ00000561653;REF123
            """;

        List<Transaction> transactions = parser.parse(csv).transactions();

        assertEquals(1, transactions.size());
        Transaction tx = transactions.get(0);
        assertNotNull(tx.transactionId());
        assertEquals(LocalDate.of(2026, 4, 15), tx.bookingDate());
        assertEquals(new BigDecimal("-99.99"), tx.amount());
        assertEquals("EXAMPLE SHOP GMBH", tx.counterpartyName());
        assertEquals("Test Description", tx.purpose());
    }
}
