# Persistence

Status: Zielbild; Maven-Modul mit Abhängigkeiten vorhanden, kein Anwendungscode.

## Verantwortung und Grenzen

EnrichedTransaction mit einem Spring-Kafka-Listener konsumieren und dauerhaft
in PostgreSQL speichern. Benutzer-ID, eigene IBAN und Buchungs-ID bilden den
eindeutigen Buchungsschlüssel. Eine erneute Lieferung desselben Schlüssels
lässt den bestehenden Datensatz unverändert. Die HTTP-Schnittstelle bietet
Einzelabruf und Liste. Elasticsearch bleibt ein optionaler abgeleiteter
Index. Bankformaterkennung und Klassifizierung gehören zur vorgelagerten
Verarbeitung.

## Ein- und Ausgänge

- Eingang: [EnrichedTransaction](../../contracts/events/enriched-transaction.md).
- Ergebnis: geplanter PostgreSQL-Datenbestand; noch kein verbindliches SQL-Schema.
- HTTP: GET für einzelne Buchungen und Buchungslisten mit generierter
  OpenAPI-Beschreibung und Swagger UI.
- Fachlicher Entwurf: [Spec 003](../specs/003-transaction-persistence/spec.md).

Das [POM](../../services/persistence-service/pom.xml) enthält Spring Boot,
Spring Kafka, JPA, PostgreSQL-Treiber, Elasticsearch, Avro und Actuator.
Startklasse, Konfiguration, Entitäten, Migrationen und Consumer fehlen.
Ein im früheren Architekturtext gezeigtes SQL-Beispiel war ein Entwurf und
keine vorhandene Migration. Das dortige `TIMESTAMP` muss mit dem fachlichen
Buchungsdatum und einem separaten Verarbeitungszeitpunkt abgeglichen werden.

## Vor Umsetzung

Betragspräzision, Datenbankschema und HTTP-Vertrag festlegen. Die in Spec 003
beschriebene Kafka-Verarbeitung gegen PostgreSQL und Kafka prüfen.

Die Compose-Datei startet lediglich PostgreSQL; dadurch existieren noch keine
Anwendungstabellen. Ein Reporting-API ist bisher ebenfalls nicht spezifiziert.

Offene Entscheidungen: Q-09 im [Register](../open-questions.md).
