# Persistence

Status – umgesetzt und mit PostgreSQL, Kafka und Schema Registry geprüft.

## Verantwortung und Grenzen

EnrichedTransaction mit einem Spring-Kafka-Listener konsumieren und dauerhaft
in PostgreSQL speichern. Benutzer-ID, eigene IBAN und Buchungs-ID bilden den
eindeutigen Buchungsschlüssel. Eine erneute Lieferung desselben Schlüssels
lässt den bestehenden Datensatz unverändert. Neben Einzelabruf und Liste je
Benutzer bietet Persistence eine benutzerübergreifende Buchungsliste und
Aggregationen mit gemeinsamen Filtern für die [Umsatzoberfläche](../specs/005-umsatzoberflaeche/spec.md).
Elasticsearch bleibt ein optionaler abgeleiteter
Index. Bankformaterkennung und Klassifizierung gehören zur vorgelagerten
Verarbeitung.

## Ein- und Ausgänge

- Eingang: [EnrichedTransaction](../../contracts/events/enriched-transaction.md).
- Datenbestand: [PostgreSQL-Schema](../../services/persistence-service/src/main/resources/db/migration/V1__create_bookings.sql).
- HTTP: [Einzelabruf, Buchungslisten und gruppierte Auswertung](../../contracts/http/persistence.openapi.yaml)
  mit generierter OpenAPI-Beschreibung und Swagger UI.
- Fehlerausgang: [Persistence-DLQ](../../contracts/events/persistence-dead-letter.md).
- Verhalten und Prüfung: [Spec 003](../specs/003-transaction-persistence/spec.md)
  und [Prüfnachweise](../specs/003-transaction-persistence/tasks.md).

Der PostgreSQL-Adapter implementiert das fachliche Repository-Interface mit
Spring `JdbcClient` und bildet die Ergebniszeilen direkt auf das Modell ab.
Flyway migriert das Schema vor Dienstbereitschaft. Mehrere Instanzen
verwenden denselben PostgreSQL-Datenbestand und dieselbe Consumer-Gruppe.
Die Eingangs-Partitionen begrenzen die Kafka-Parallelität. Start und
Konfiguration stehen in der [Service-README](../../services/persistence-service/README.md).
