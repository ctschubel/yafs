# Schnittstellenverträge

Dieses Maven-Modul enthält die bestehenden Avro-Schemas und deren Java-
Codegenerierung. Die zusätzliche Dokumentation trennt beobachteten Bestand
von beschlossenem, noch nicht implementiertem Verhalten.

| Schnittstelle | Struktur | Semantik und Stand |
| --- | --- | --- |
| Ingestion HTTP | [OpenAPI](http/ingestion.openapi.yaml) | Implementiert und mit dem paketierten Dienst lokal geprüft. |
| Classification Admin HTTP | [OpenAPI](http/classification-admin.openapi.yaml) | CRUD und Export des Regelstands auf der lokalen Instanz. |
| Persistence HTTP | [OpenAPI](http/persistence.openapi.yaml) | Einzelabruf und Liste je Benutzer nach Spec 003 sowie benutzerübergreifende Liste, Suche und gruppierte Summen nach Spec 005. |
| RawTransaction | [Avro](src/main/avro/raw-transaction.avsc) | [Event-Semantik](events/raw-transaction.md), Producer implementiert und gegen Kafka getestet. |
| EnrichedTransaction | [Avro](src/main/avro/enriched-transaction.avsc) | [Event-Semantik](events/enriched-transaction.md), Producer ist Classification, Consumer ist Gegenstand von Spec 003. |
| DeadLetterRecord | [Avro](src/main/avro/dead-letter-record.avsc) | [Wiederverwendbarer Nachrichtentyp](events/dead-letter-record.md) für nicht verarbeitbare Kafka-Records. |
| Classification-DLQ | [DeadLetterRecord](events/dead-letter-record.md) | [Vertrag](events/classification-dead-letter.md) für dauerhaft ungültige Raw-Events. |
| Persistence-DLQ | [DeadLetterRecord](events/dead-letter-record.md) | [Vertrag](events/persistence-dead-letter.md) für dauerhaft ungültige Enriched-Events. |

## Pflege

- Avro-Dateien sind die zentrale Quelle der strukturellen Eventdefinitionen.
  Der [Maven-Build](pom.xml) erzeugt daraus Java-Klassen. Keine manuell gepflegten
  Parallelklassen oder Kopien der Felddefinitionen anlegen.
- Event-Markdown ergänzt Bedeutung, Verantwortung, Keys, Fehler- und
  Wiederholungsverhalten. Gemeinsame Begriffe stehen in der [Domäne](../docs/domain.md).
- Bei Änderungen alle Producer/Consumer und bereits gespeicherte Events prüfen.
  Defaultwerte sind kein allgemeiner Beleg für kompatible Evolution.
- Beide neuen Avro-Schemas wurden lokal gegen die früheren Schemas mit
  Schema Registry und BACKWARD geprüft. RawTransaction wurde außerdem aus
  Kafka deserialisiert.

## Importvertrag

[ADR 0003](../docs/decisions/0003-import-validation-and-acknowledgement.md) und
[ADR 0004](../docs/decisions/0004-account-scoped-deduplication.md) verlangen
einen Pflicht-Header zur Benutzerzuordnung, Kontobezug, dateiweite Validierung
und bestätigten Versand. Die Import-Spec verlangt zusätzlich das Format bei
jedem Request. [ADR 0005](../docs/decisions/0005-deduplication-in-persistence.md)
legt den Duplikatschutz in PostgreSQL fest. Der HTTP-Erfolgszähler umfasst
Kafka-bestätigte Events, auch wenn die Buchung schon gespeichert ist.
Das [gemeinsame Buchungsmodell](events/transaction-mvp.md) gilt für beide
Bankprofile. Der Request verwendet `X-User-Id`, `format` und die CSV im Body.
Die eigene IBAN stammt aus der CSV. Details stehen in
der [Import-Spec](../docs/specs/001-csv-import/spec.md).
