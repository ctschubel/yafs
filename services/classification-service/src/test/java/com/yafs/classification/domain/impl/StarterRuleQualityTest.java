package com.yafs.classification.domain.impl;

import com.yafs.classification.domain.PreparedRuleSet;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Evaluates the starter rules against additional labeled synthetic bookings from both bank profiles. */
class StarterRuleQualityTest {
    /** Checks that classified bookings match their labels and counts the cases left uncategorized. */
    @Test
    void measuresStarterRulesOnAdditionalLabeledBookingsFromBothBankProfiles() throws IOException {
        List<Booking> bookings = List.of(
                new Booking("DKB", "LIDL", "Kartenzahlung", "-26.21", "groceries"),
                new Booking("DKB", "Hausverwaltung 42", "Abbuchung/Warmmiete Juni", "-910.00", "housing"),
                new Booking("DKB", "PayPal", "Vorgang 114: Zahlung an Deutsche Bahn.", "-79.90", "transport"),
                new Booking("DKB", "DB Vertrieb GmbH", "Rückerstattung Beleg 12", "39.90", "transport"),
                new Booking("DKB", "PayPal", "Gutschrift Zahlung an Deutsche Bahn", "9.90", "uncategorized"),
                new Booking("DKB", "LIDL Filiale 348", "Karte 04/26", "-14.21", "uncategorized"),
                new Booking("Volksbank", "ARBEITGEBER BEISPIEL", "LOHNZAHLUNG JUNI/2026", "2840.12", "salary"),
                new Booking("Volksbank", "Beispielwerke eG", "Versorger: Gasabschlag, Kundennr. 38", "-64.00", "utilities"),
                new Booking("Volksbank", "Burger\u202fKing", "Kartenzahlung 62", "-10.20", "dining"),
                new Booking("Volksbank", null, "SEPA-Übertrag", "72.00", "uncategorized"),
                new Booking("Volksbank", "Sportverein Beispiel", "Vereinsversicherungsbeitrag", "-6.00", "uncategorized"),
                new Booking("Volksbank", "Beispiel GmbH", "Abschlag für Auftrag 09", "-10.00", "uncategorized"));

        PreparedRuleSet starter;
        try (var source = new ClassPathResource("classification-default.json").getInputStream()) {
            starter = new RuleSetCompilerImpl().read(source);
        }
        int assigned = 0;
        int correctAssignments = 0;
        for (Booking booking : bookings) {
            String predicted = starter.classify(booking.counterparty(), booking.purpose(), new BigDecimal(booking.amount()))
                    .categoryId();
            if (!"uncategorized".equals(predicted)) {
                assigned++;
                if (predicted.equals(booking.categoryId())) {
                    correctAssignments++;
                }
            }
            assertThat(predicted).as("%s: %s", booking.profile(), booking.purpose()).isEqualTo(booking.categoryId());
        }
        assertThat(assigned).isEqualTo(7);
        assertThat(correctAssignments).isEqualTo(7);
        assertThat(bookings.size() - assigned).isEqualTo(5);
    }

    /**
     * Synthetic booking and its expected classification used for catalog evaluation.
     *
     * @param profile import profile represented by the booking
     * @param counterparty synthetic counterparty name
     * @param purpose synthetic payment purpose
     * @param amount synthetic amount as a decimal string
     * @param categoryId expected category ID
     */
    private record Booking(String profile, String counterparty, String purpose, String amount, String categoryId) {}
}
