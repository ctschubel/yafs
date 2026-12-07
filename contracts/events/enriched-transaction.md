# EnrichedTransaction

## Schnittstelle

- Struktur: [EnrichedTransaction Avro](../src/main/avro/enriched-transaction.avsc).
- Producer: Classification. Der Consumer gehört zu [Spec 003](../../docs/specs/003-transaction-persistence/spec.md).
- Standard-Topic: `enriched-transactions`.
- Namespace/Record: `yafs.events.EnrichedTransaction`.

## Fachliche Absicht

Die [gemeinsamen Buchungsfelder](transaction-mvp.md) werden aus Raw übernommen.

Classification ergänzt die normalisierte Gegenpartei, die Kategorie-ID
und den verwendeten Regelstand nach
[Spec 002](../../docs/specs/002-rule-based-classification/spec.md).
`merchantNormalized` dient der Gruppierung und ist bei fehlender
Gegenpartei leer. `classificationConfigVersion` enthält den
SHA-256-Fingerabdruck des Regelstands. `classificationRuleId` benennt den
Treffer, soweit vorhanden. Beim Fallback lautet die Kategorie
`uncategorized` und die Regel-ID ist null. `isRecurring=false` bedeutet
für die Ausgabe dieses Inkrements „nicht geprüft“.

Die Bedeutung gemeinsamer Werte steht in der [Domäne](../../docs/domain.md).
Classification übernimmt Benutzer, Konto, Zeilenhash und alle anderen
gemeinsamen Buchungsfelder aus Raw. Der Kafka-Key entspricht weiterhin
dem Zeilenhash. Benutzer, Konto und Zeilenhash bilden den Buchungsschlüssel in
Persistence gemäß [ADR 0006](../../docs/decisions/0006-csv-row-hash.md).

## Zustellung und Kompatibilität

Ein erneut gelieferter Raw-Record kann ein weiteres Enriched-Event
erzeugen. Die gespeicherten Offsets richten sich nach dem Batch-Vertrag
in [ADR 0008](../../docs/decisions/0008-classification-batch-failure.md).
Bei fachlich ungültigen Raw-Records greift die
[Classification-DLQ](classification-dead-letter.md). Die gezielte
Änderung gespeicherter Buchungen gehört zur Neuklassifizierung in Spec 004.

Persistence verarbeitet Events im At-least-once-Verfahren. Ein erfolgreicher
Datenbank-Commit ermöglicht die Bestätigung des Enriched-Offsets, auch
bei einem Duplikat. Die von Ingestion gelieferte Benutzer-ID ist frei von
führendem und abschließendem Leerraum. Persistence prüft diese Form beim
Empfang, damit die gespeicherte Kennung über HTTP abrufbar ist. Für dauerhaft
ungültige Enriched-Records gilt der
[Persistence-DLQ-Vertrag](persistence-dead-letter.md).

Die beiden Klassifizierungsfelder sind nullable und haben den Avro-Default
null, damit vorherige Enriched-Events weiterhin gelesen werden können.
