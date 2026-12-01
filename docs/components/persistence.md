# Persistence

Status: Zielbild; Maven-Modul mit Abhängigkeiten vorhanden, kein Anwendungscode.

## Verantwortung und Grenzen

EnrichedTransaction konsumieren und dauerhaft in PostgreSQL speichern.
Eine erneut gelieferte Buchungs-ID für dieselbe Buchung führt zu keinem weiteren
Datensatz oder Update. Elasticsearch bleibt
ein optionaler abgeleiteter Index. Keine Bankformaterkennung oder eigenständige
Klassifizierungslogik.

## Ein- und Ausgänge

- Eingang: [EnrichedTransaction](../../contracts/events/enriched-transaction.md).
- Ergebnis: geplanter PostgreSQL-Datenbestand; noch kein verbindliches SQL-Schema.
- Fachlicher Entwurf: [Spec 003](../specs/003-transaction-persistence/spec.md).

Das [POM](../../services/persistence-service/pom.xml) enthält Spring Boot,
Spring Kafka, JPA, PostgreSQL-Treiber, Elasticsearch, Avro und Actuator.
Startklasse, Konfiguration, Entitäten, Migrationen und Consumer fehlen.
Ein im früheren Architekturtext gezeigtes SQL-Beispiel war ein Entwurf und
keine vorhandene Migration. Das dortige `TIMESTAMP` muss mit dem fachlichen
Buchungsdatum und einem separaten Verarbeitungszeitpunkt abgeglichen werden.

## Vor Umsetzung

Konto- und Buchungsidentität, Eindeutigkeitsregeln, Betragspräzision und
Korrekturverhalten festlegen. Datenbank-Commit und Offset-Bestätigung so planen,
dass ein Absturz keine bestätigten, aber ungespeicherten Events verdeckt und
Wiederzustellung keine zweite Buchung erzeugt.

Die Compose-Datei startet lediglich PostgreSQL; dadurch existieren noch keine
Anwendungstabellen. Ein Reporting-API ist bisher ebenfalls nicht spezifiziert.

Offene Entscheidungen: Q-09 und Q-10 im [Register](../open-questions.md).
