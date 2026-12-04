# DeadLetterRecord

Struktur: [DeadLetterRecord Avro](../src/main/avro/dead-letter-record.avsc).
Erster Einsatz ist die [Classification-DLQ](classification-dead-letter.md).

Ein `DeadLetterRecord` beschreibt einen Eingangsrecord, den ein Consumer
dauerhaft nicht verarbeiten kann. Der Typ ist unabhängig vom Schema des
ursprünglichen Payloads.

| Inhalt | Semantik |
| --- | --- |
| `original` | Ursprünglicher Kafka-Key und Payload als Bytes, jeweils mit demselben Nullzustand wie im Eingangsrecord. Ursprüngliche Header als geordnete Liste. So bleiben auch unlesbare Inhalte erhalten. |
| `source` | Ursprüngliches Topic, Partition und Offset. Dieses Tupel identifiziert die Eingangsposition innerhalb des Kafka-Clusters. |
| `consumerGroup` | Consumer-Gruppe, in deren Verarbeitung der Fehler auftrat. Zusammen mit der Herkunft macht sie wiederholte DLQ-Lieferungen für denselben Consumer erkennbar. |
| `error` | Stabiler Fehlercode und lesbare Beschreibung. Der jeweilige Consumer-Vertrag definiert zulässige Fehlergründe. |

Der Typ kann für getrennte DLQ-Topics mehrerer Consumer verwendet werden.
Der jeweilige Consumer-Vertrag legt Topic, Fehlergründe und
Bestätigungsverhalten fest. Zugriff, Aufbewahrung und Wiederverarbeitung
werden pro DLQ geregelt. Der DLQ-Record wird als Avro-Event über die
Schema Registry kodiert. Das Feld `original` bewahrt die Kafka-Bytes
des Eingangsrecords unverändert.
