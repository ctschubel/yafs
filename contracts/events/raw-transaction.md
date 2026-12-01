# RawTransaction

Ingestion veröffentlicht `yafs.events.RawTransaction` auf `raw-transactions`.
Der Event enthält eine normalisierte Buchung vor der Klassifizierung.
Der [gemeinsame Vertrag](transaction-mvp.md) erklärt die Felder.
Das [Avro-Schema](../src/main/avro/raw-transaction.avsc) definiert die Struktur.

## Publikation und Schlüssel

Ingestion setzt bei neuen Events Benutzer-ID und eigene IBAN. Die Buchungs-ID
und der Kafka-Key sind der SHA-256-Zeilenhash nach
[ADR 0006](../../docs/decisions/0006-csv-row-hash.md). Ein Wiederimport darf
dieselbe Buchung erneut veröffentlichen. Persistence prüft später die Kombination
aus Benutzer, Konto und Hash gemäß [ADR 0005](../../docs/decisions/0005-deduplication-in-persistence.md).

Die API meldet Erfolg nach Kafka-Bestätigung. Bei fehlender Bestätigung
bleibt der Ausgang des bereits begonnenen Sends unklar. Der Ablauf und die
Antwortzähler stehen im [HTTP-Vertrag](../http/ingestion.openapi.yaml).

## Schemaevolution

Die neue Schema-Version liest `timestamp`, `merchant` und `description`
aus früheren Events über Avro-Aliase. Bei alten Events sind die neuen Felder
`userId` und `accountIban` null, und `transactionId` kann eine UUID sein.
Solche Events müssen nachgelagert gesondert behandelt werden, da Benutzer
und Konto aus ihnen fehlen.

Die Schema Registry hat die Kompatibilität in Leserichtung vom alten zum
neuen Schema bestätigt. Consumer mit dem alten Reader-Schema müssen vor
dem Einsatz der neuen Producer-Version aktualisiert werden.
