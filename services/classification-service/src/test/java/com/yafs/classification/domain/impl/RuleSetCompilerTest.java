package com.yafs.classification.domain.impl;

import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ClassificationResult;
import com.yafs.classification.model.ConfigValidationException;
import com.yafs.classification.model.Alias;
import com.yafs.classification.model.Category;
import com.yafs.classification.model.Rule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Checks rule matching, normalization, canonical export, and configuration validation. */
class RuleSetCompilerTest {
    private static final Category FALLBACK = new Category("uncategorized", "Nicht kategorisiert", "active");
    private static final Category SALARY = new Category("salary", "Lohn und Gehalt", "active");
    private static final Rule SALARY_RULE = new Rule("salary-rule", "salary", 10, null, "gehaltszahlung", "positive");

    private final RuleSetCompiler compiler = new RuleSetCompilerImpl();

    /** Runs the documented catalog examples against the bundled configuration. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Aldi                     | VISA Debitkartenumsatz  | -14.00   | groceries     | merchant-aldi                | aldi
            ALDI SUED                |                         | -41.60   | groceries     | merchant-aldi-sued           | ALDI SÜD
            ALDI SÜD Filiale 1234    |                         | -41.60   | groceries     | merchant-aldi-sued           | aldi süd filiale 1234
            Filiale ALDI SUED        |                         | -41.60   | groceries     | merchant-aldi-sued           | filiale aldi sued
            ALDI.NORD/BEISPIELSTADT  | Kartenzahlung          | -18.00   | groceries     | merchant-aldi-nord           | aldi.nord/beispielstadt
            ALDI TALK                |                         | -15.00   | uncategorized |                              | aldi talk
            Kaufland                 | VISA Debitkartenumsatz  | -12.00   | groceries     | merchant-supermarkets        | kaufland
            Penny                    | VISA Debitkartenumsatz  | -23.00   | groceries     | merchant-supermarkets        | penny
            famila                   | VISA Debitkartenumsatz  | -34.00   | groceries     | merchant-supermarkets        | famila
            Hornbach                 | VISA Debitkartenumsatz  | -45.00   | home-improvement | merchant-home-improvement | hornbach
            BAUHAUS                  | VISA Debitkartenumsatz  | -56.00   | home-improvement | merchant-home-improvement | bauhaus
            OBI Markt                | Kartenzahlung          | -16.00   | home-improvement | merchant-home-improvement | obi markt
            JET                      | VISA Debitkartenumsatz  | -67.00   | fuel          | merchant-fuel                | jet
            Shell Station            | Kartenzahlung          | -24.00   | fuel          | merchant-fuel                | shell station
            Station Aral             | Kartenzahlung          | -32.00   | fuel          | merchant-fuel                | station aral
            ESSO                     | Kartenzahlung          | -40.00   | fuel          | merchant-fuel                | esso
            TotalEnergies            | Kartenzahlung          | -48.00   | fuel          | merchant-fuel                | totalenergies
            SB Tank                  | Kartenzahlung          | -61.00   | fuel          | merchant-fuel                | sb tank
            team Tankstelle Musterstadt | Kartenzahlung      | -51.00   | fuel          | merchant-fuel                | team tankstelle musterstadt
            SCORE                    | Kartenzahlung          | -44.00   | fuel          | merchant-score               | score
            SCORE Media              | Kartenzahlung          | -44.00   | uncategorized |                              | score media
            Avia                     | Kartenzahlung          | -49.00   | fuel          | merchant-fuel                | avia
            Budni                    | Kartenzahlung          | -12.00   | drugstore     | merchant-drugstores          | budni
            dm-drogerie              | Kartenzahlung          | -14.00   | drugstore     | merchant-drugstores          | dm-drogerie
            Rossmann                 | Kartenzahlung          | -16.00   | drugstore     | merchant-drugstores          | rossmann
            Hagebaumarkt              | Kartenzahlung          | -37.00   | home-improvement | merchant-home-improvement | hagebaumarkt
            Moelders.Baucentrum/Beispielstadt | Kartenzahlung  | -48.00   | home-improvement | merchant-home-improvement | moelders.baucentrum/beispielstadt
            Mölders Baucentrum      | Kartenzahlung          | -48.00   | home-improvement | merchant-home-improvement | mölders baucentrum
            Bäckerei Beispiel        | Kartenzahlung          | -5.50    | dining        | merchant-bakery              | bäckerei beispiel
            Baeckerei Beispiel       | Kartenzahlung          | -5.50    | dining        | merchant-bakery              | baeckerei beispiel
            Cosmos Versicherung Aktiengesellschaft | Kfz-Beitrag         | -55.00 | insurance | merchant-insurance | cosmos versicherung aktiengesellschaft
            Barmenia Allgemeine Vers. AG          | Tierversicherung/Vertrag | -26.00 | insurance | merchant-insurance | barmenia allgemeine vers. ag
            REWE                     | Erstattung              | +7.50    | groceries     | merchant-rewe                | rewe
            REWE MARKT               |                         | -20.00   | groceries     | merchant-rewe                | rewe markt
            MARKT REWE               |                         | -22.00   | groceries     | merchant-rewe                | markt rewe
            TRANSACTION REWE         |                         | -25.00   | groceries     | merchant-rewe                | transaction rewe
            REWEAR                   |                         | -26.00   | uncategorized |                              | rewear
            SUPERREWE                |                         | -26.00   | uncategorized |                              | superrewe
            Beispiel GmbH            | Erstattung REWE         | +7.50    | uncategorized |                              | beispiel gmbh
            DB Vertrieb GmbH         |                         | -23.00   | transport     | merchant-deutsche-bahn       | Deutsche Bahn
            McDonald’s               |                         | -12.40   | dining        | merchant-mcdonalds           | McDonald's
            PayPal                   | Zahlung an Deutsche Bahn| -23.00   | transport     | paypal-deutsche-bahn          | paypal
            PayPal                   | Zahlung                 | -23.00   | uncategorized |                              | paypal
                                     | Wohnungsmiete Oktober  | -800.00  | housing       | purpose-wohnungsmiete       |
            Hausverwaltung Beispiel | Miete Musterweg 1        | -700.00  | housing       | purpose-miete                | hausverwaltung beispiel
                                     | Miete                    | -700.00  | housing       | purpose-miete                |
                                     | Miete                    | +700.00  | uncategorized |                              |
                                     | Miete Transporter        | -70.00   | uncategorized | purpose-miete-transporter    |
            Naturwerke GmbH          | Abschlag Strom April     | -56.00   | housing       | provider-housing-electricity | naturwerke gmbh
            E.ON Energie Deutschland GmbH | Abschlag 09 Strom  | -64.00   | housing       | provider-housing-electricity | e.on energie deutschland gmbh
            Naturwerke GmbH          | Abschlag                 | -56.00   | uncategorized |                              | naturwerke gmbh
            Beispielwerke GmbH       | Abschlag Strom April     | -56.00   | uncategorized |                              | beispielwerke gmbh
                                     | Stromabschlag November  | -64.00   | utilities     | purpose-stromabschlag        |
                                     | Versicherungsbeitrag Januar | -49.00 | insurance   | purpose-versicherungsbeitrag |
                                     | Gehaltszahlung Oktober  | +2400.00 | salary        | purpose-gehaltszahlung       |
                                     | Gehaltszahlung Oktober  | -2400.00 | uncategorized |                              |
                                     | Umbuchung               | -200.00  | uncategorized |                              |
            REWE                     | Stromabschlag           | -30.00   | groceries     | merchant-rewe                | rewe
                                     |                         | 0.00     | uncategorized |                              |
            """)
    void classifiesAllDocumentedStarterCases(String name, String purpose, String amount, String categoryId,
                                             String ruleId, String normalizedName) throws IOException {
        assertThat(starter().classify(name, purpose, new BigDecimal(amount)))
                .isEqualTo(new ClassificationResult(categoryId, normalizedName, ruleId));
    }

    /** Verifies that alias and direct names yield the same canonical counterparty. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ALDI SUED        | aldi süd     | ALDI SÜD
            DB Vertrieb GmbH | DEUTSCHE BAHN| Deutsche Bahn
            McDonald’s       | mcdonald's   | McDonald's
            """)
    void groupsStarterAliasesWithTheDirectCanonicalName(String alias, String direct, String canonical)
            throws IOException {
        PreparedRuleSet rules = starter();
        ClassificationResult aliased = rules.classify(alias, null, BigDecimal.TEN);
        assertThat(aliased.merchantNormalized()).isEqualTo(canonical);
        assertThat(rules.classify(direct, null, BigDecimal.TEN)).isEqualTo(aliased);
    }

    /** Verifies that alias order has no effect on the selected display name. */
    @Test
    void choosesOneCanonicalDisplayForEquivalentTargetsRegardlessOfAliasOrder() {
        var first = new Alias("first", "Merchant A", "Beispiel GmbH");
        var second = new Alias("second", "Merchant B", "BEISPIEL GMBH");
        for (List<Alias> aliases : List.of(List.of(first, second), List.of(second, first))) {
            PreparedRuleSet rules = compiler.compile(new ClassificationConfig(List.of(FALLBACK), List.of(), aliases));
            for (String name : List.of("Merchant A", "merchant B", "Beispiel GmbH", "BEISPIEL\u00a0GMBH")) {
                assertThat(rules.classify(name, null, BigDecimal.ONE).merchantNormalized()).isEqualTo("BEISPIEL GMBH");
            }
        }
    }

    /** Checks Unicode normalization and single-step alias resolution. */
    @Test
    void normalizesUnicodeAndResolvesOnlyOneExactAlias() {
        var firstAlias = new Alias("first", "Cafe\u0301\u0085１", "Café 2");
        var secondAlias = new Alias("second", "Café 2", "Café 3");
        var zeroRule = new Rule("zero", "salary", 10, "Ｃａｆｅ́\u202f２", "A.B\u00a0Café", "zero");
        var rules = compiler.compile(new ClassificationConfig(List.of(FALLBACK, SALARY), List.of(zeroRule),
                List.of(firstAlias, secondAlias)));

        assertThat(rules.classify("\tＣＡＦÉ\u2003\u2003１\u2028", "BELEG: a.b\u2004cafe\u0301 /", new BigDecimal("-0.00")))
                .isEqualTo(new ClassificationResult("salary", "Café 2", "zero"));
        assertThat(rules.classify("Café 2", "a.b café", BigDecimal.ZERO))
                .isEqualTo(new ClassificationResult("uncategorized", "Café 3", null));
        assertThat(rules.classify("Café 10", "a.b café", BigDecimal.ZERO))
                .isEqualTo(new ClassificationResult("uncategorized", "café 10", null));
        assertThat(rules.classify("Café 1", "axb café", BigDecimal.ZERO).categoryId()).isEqualTo("uncategorized");
        assertThat(rules.classify("Café 1", "a.b café", BigDecimal.ONE).categoryId()).isEqualTo("uncategorized");
        assertThat(rules.classify("Café 1", "\u00a0\u0085", BigDecimal.ZERO).categoryId()).isEqualTo("uncategorized");
    }

    /** Checks that purpose phrases match complete words in Unicode text. */
    @Test
    void checksUnicodeWordBoundariesOnBothSidesOfPurposePhrase() {
        PreparedRuleSet rules = compiler.compile(config(SALARY_RULE));

        for (String purpose : List.of("vorGehaltszahlung", "gehaltszahlung2", "gehaltszahlung_",
                "äGehaltszahlung", "gehaltszahlungé", "𐐀Gehaltszahlung", "gehaltszahlung𐐀",
                "gehaltszahlung\u0903")) {
            assertThat(rules.classify(null, purpose, BigDecimal.ONE).categoryId())
                    .as("purpose %s", purpose)
                    .isEqualTo("uncategorized");
        }
        assertThat(rules.classify(null, "(Gehaltszahlung), Juni", BigDecimal.ONE))
                .isEqualTo(new ClassificationResult("salary", null, "salary-rule"));
    }

    /** Checks alternative phrases, normalization, other rule conditions, and priority over an exact name. */
    @Test
    void matchesAnyCounterpartyPhraseTogetherWithTheOtherConditions() {
        var exact = new Rule("exact", "uncategorized", 10, "REWE", null, null);
        var groceries = new Category("groceries", "Lebensmittel", "active");
        var phrases = new ArrayList<>(List.of("ＲＥＷＥ", "ALDI\u202fNORD", "A.B"));
        var contains = new Rule("groceries", "groceries", 20, null, phrases, "Kartenzahlung", "negative");
        PreparedRuleSet rules = compiler.compile(new ClassificationConfig(
                List.of(FALLBACK, groceries), List.of(exact, contains), List.of()));
        phrases.clear();
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(contains.counterpartyContainsPhrases()::clear);

        BigDecimal debit = BigDecimal.ONE.negate();
        for (String name : List.of("REWE", "Markt (REWE)", "Filiale ALDI NORD", "A.B Shop")) {
            assertThat(rules.classify(name, "Kartenzahlung", debit).ruleId()).isEqualTo("groceries");
        }
        assertThat(rules.classify("REWE", "Überweisung", debit).ruleId()).isEqualTo("exact");
        assertThat(rules.classify("REWE Markt", "Überweisung", debit).ruleId()).isNull();
        assertThat(rules.classify("REWE Markt", "Kartenzahlung", BigDecimal.ONE).ruleId()).isNull();
        assertThat(rules.classify("AXB Shop", "Kartenzahlung", debit).ruleId()).isNull();
    }

    /**
     * Rejects wrong JSON types, missing phrases, and blank entries when loading a start configuration.
     *
     * @param jsonValue JSON value supplied for the counterparty phrase list
     */
    @ParameterizedTest
    @ValueSource(strings = {"null", "\"REWE\"", "[]", "[null]", "[7]", "[\"  \"]"})
    void rejectsMalformedCounterpartyPhraseListsInJson(String jsonValue) {
        String config = """
                {
                  "categories":[{"id":"uncategorized","displayName":"Sonstiges","status":"active"}],
                  "rules":[{"id":"sample","categoryId":"uncategorized","priority":1,"counterpartyContainsPhrases":%s}],
                  "aliases":[]
                }
                """.formatted(jsonValue);
        assertThatThrownBy(() -> compiler.read(new ByteArrayInputStream(config.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOfAny(ConfigValidationException.class, IOException.class);
    }

    /** Verifies that export bytes are protected from mutation, independent of input order, and reloadable. */
    @Test
    void canonicalExportIsImmutableOrderIndependentAndReloadable() throws Exception {
        PreparedRuleSet initial = starter();
        ClassificationConfig config = initial.config();
        assertThat(config.categories()).hasSize(12);
        assertThat(config.rules()).hasSize(28);
        assertThat(config.aliases()).hasSize(3);

        var categories = new ArrayList<>(config.categories());
        var rules = new ArrayList<>(config.rules());
        var aliases = new ArrayList<>(config.aliases());
        Collections.reverse(categories);
        Collections.reverse(rules);
        Collections.reverse(aliases);
        PreparedRuleSet reordered = compiler.compile(new ClassificationConfig(categories, rules, aliases));
        categories.clear();
        rules.clear();
        aliases.clear();
        assertThat(reordered.config()).isEqualTo(config);
        assertThat(reordered.canonicalJson()).isEqualTo(initial.canonicalJson());
        assertThat(reordered.version()).isEqualTo(initial.version());
        byte[] export = initial.canonicalJson();
        assertThat(compiler.read(new ByteArrayInputStream(export)).version()).isEqualTo(initial.version());
        assertThat(initial.version()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(export)));
        export[0] = 0;
        assertThat(initial.canonicalJson()[0]).isEqualTo((byte) '{');
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(config.rules()::clear);
    }

    /** Verifies that internally conflicting configurations are reported as conflicts. */
    @ParameterizedTest
    @MethodSource("conflictingConfigurations")
    void rejectsConflictingConfigurations(ClassificationConfig config) {
        assertThatExceptionOfType(ConfigValidationException.class).isThrownBy(() -> compiler.compile(config))
                .satisfies(error -> assertThat(error.conflict()).isTrue());
    }

    /** Verifies that malformed configurations are rejected as validation errors. */
    @ParameterizedTest
    @MethodSource("invalidConfigurations")
    void rejectsInvalidConfigurations(ClassificationConfig config) {
        assertThatExceptionOfType(ConfigValidationException.class).isThrownBy(() -> compiler.compile(config))
                .satisfies(error -> assertThat(error.conflict()).isFalse());
    }

    /** Supplies inputs that violate uniqueness, fallback, or category reference constraints. */
    private static Stream<ClassificationConfig> conflictingConfigurations() {
        return Stream.of(
                new ClassificationConfig(List.of(FALLBACK, FALLBACK), List.of(), List.of()),
                new ClassificationConfig(List.of(SALARY), List.of(), List.of()),
                new ClassificationConfig(List.of(FALLBACK, new Category("salary", "Lohn", "retired")),
                        List.of(SALARY_RULE), List.of()),
                new ClassificationConfig(List.of(FALLBACK), List.of(SALARY_RULE), List.of()),
                config(SALARY_RULE, SALARY_RULE),
                config(SALARY_RULE, new Rule("duplicate-priority", "salary", 10, "Firma", null, null)),
                new ClassificationConfig(List.of(FALLBACK), List.of(),
                        List.of(new Alias("one", "Ａ\u00a0B", "Firma"), new Alias("two", "a b", "Firma 2"))),
                new ClassificationConfig(List.of(FALLBACK), List.of(),
                        List.of(new Alias("same", "a", "Firma"), new Alias("same", "b", "Firma 2"))));
    }

    /** Supplies malformed or incomplete configurations for validation tests. */
    private static Stream<ClassificationConfig> invalidConfigurations() {
        return Stream.of(
                new ClassificationConfig(List.of(FALLBACK), null, List.of()),
                new ClassificationConfig(List.of(FALLBACK, new Category("salary", " ", "active")), List.of(), List.of()),
                new ClassificationConfig(List.of(FALLBACK, new Category("salary", "Lohn", "invalid")), List.of(), List.of()),
                config(new Rule("case", "salary", 10, null, null, "positive")),
                config(new Rule("case", "salary", 10, null, "\u00a0\u0085 ", "positive")),
                config(new Rule("case", "salary", 10, " ", "gehaltszahlung", "positive")),
                config(new Rule("case", "salary", 0, "Firma", null, null)),
                config(new Rule("case", "salary", null, "Firma", null, null)),
                config(new Rule("case", "salary", 10, "Firma", null, "crosswise")),
                config(new Rule("UPPER", "salary", 10, "Firma", null, null)),
                new ClassificationConfig(List.of(FALLBACK), List.of(),
                        List.of(new Alias("blank", "Firma", "\u00a0 "))));
    }

    /** Builds a minimal valid configuration around the supplied rules. */
    private static ClassificationConfig config(Rule... rules) {
        return new ClassificationConfig(List.of(FALLBACK, SALARY), List.of(rules), List.of());
    }

    /** Compiles the bundled starter configuration for matching tests. */
    private PreparedRuleSet starter() throws IOException {
        try (var input = new ClassPathResource("classification-default.json").getInputStream()) {
            return compiler.read(input);
        }
    }
}
