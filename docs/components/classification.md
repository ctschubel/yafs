# Classification

Status: Zielbild; Maven-Modul mit Abhängigkeiten vorhanden, kein Anwendungscode.

## Verantwortung und Grenzen

RawTransaction konsumieren, Gegenparteien normalisieren, Kategorien zuordnen
und EnrichedTransaction veröffentlichen. Wiederkehrende Zahlungen sind eine
beabsichtigte Erweiterung ohne präzise Regeln. Kein CSV-Parsing und keine
Übernahme der finalen Speicherverantwortung.

## Ein- und Ausgänge

- Eingang: [RawTransaction](../../contracts/events/raw-transaction.md).
- Ausgang: [EnrichedTransaction](../../contracts/events/enriched-transaction.md).
- Fachlicher Entwurf: [Spec 002](../specs/002-rule-based-classification/spec.md).

Spring Boot, Spring Kafka, Avro, Registry-Serializer, Actuator und Test-
Abhängigkeiten sind im [POM](../../services/classification-service/pom.xml)
vorbereitet. Es gibt noch keine Startklasse, Consumer-/Producer-Konfiguration,
Regeln, Zustandsverwaltung oder Anwendungstests.

## Vor Umsetzung

Regeln, Prioritäten, Fallback-Kategorie und Fehlerverhalten festlegen. Das
Replay-Verhalten bei neuen Regelversionen sowie die Erhaltung der fachlichen
Identität klären. Falls Wiederkehrerkennung Teil des Inkrements wird, benötigte
Historie und Partitionierung planen; ein Schlüssel pro einzelner Buchung
garantiert keine Reihenfolge aller Buchungen eines Kontos.

Offene Entscheidungen: Q-07, Q-08 und Q-10 im [Register](../open-questions.md).
