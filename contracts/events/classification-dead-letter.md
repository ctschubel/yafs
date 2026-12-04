# Classification Dead-Letter Queue

Vertrag zu [Spec 002](../../docs/specs/002-rule-based-classification/spec.md).
Standard-Topic ist `raw-transactions-classification-dlq`.

## Verantwortung und Inhalt

Classification veröffentlicht dauerhaft ungültige Records aus
`raw-transactions` in ein separates Kafka-Topic. Der vorgesehene
Nachrichtentyp ist [DeadLetterRecord](dead-letter-record.md).
Classification setzt die Consumer-Gruppe auf die Gruppe, die den
Raw-Record verarbeitet hat.

| Fehlercode | Bedeutung |
| --- | --- |
| `INVALID_AVRO` | Dauerhaft unlesbares Avro, fehlender Payload oder falscher Avro-Nachrichtentyp. |
| `MISSING_BOOKING_CONTEXT` | Fehlender Benutzer- oder Kontobezug, etwa bei älteren Events. |
| `INVALID_TRANSACTION` | Ungültige Buchungsdaten oder Kafka-Key. |

Zugriffsrechte und Aufbewahrung berücksichtigen, dass die Bytes
Buchungsdaten enthalten können. Für Logs genügen Fehlercode und Kafka-Position.

## Behandlung und Zustellung

- Ein dauerhaft unlesbares Avro-Event oder ein Raw-Event ohne erforderlichen
  Benutzer- oder Kontobezug geht in die DLQ.
- Eine valide Buchung ohne passenden Klassifizierungshinweis ergibt ein
  reguläres Enriched-Event mit `uncategorized`.
- Ein vorübergehender Ausfall von Kafka oder Schema Registry ist ein
  Infrastrukturfehler und folgt der Retry-Strategie des Consumers.
- Der bestätigte DLQ-Versand schließt den Eingangsrecord für die
  Offset-Bestätigung des Batches ab. Bei dauerhaft fehlgeschlagenem
  DLQ-Versand endet die Anwendung mit Fehlerstatus und lässt den Batch
  offen. Ein erneuter Batch nach einem Absturz kann dieselbe
  Eingangsposition erneut in die DLQ schreiben.

## Lokaler Betrieb

Ein lokal automatisch angelegtes Topic erbt die siebentägige
Aufbewahrung aus der [Compose-Konfiguration](../../infrastructure/docker-compose.yml).
In einer bereitgestellten Umgebung legt der Kafka-Betrieb das Topic
vorab mit passender Aufbewahrung und eingeschränktem Zugriff an.
Korrigierte Buchungen werden bei Bedarf bewusst erneut an den normalen
Eingang gesendet. Ein Test der Korrektur verwendet synthetische Daten.
