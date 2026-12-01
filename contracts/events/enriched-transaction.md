# EnrichedTransaction

Status: Avro-Schema vorhanden; Producer, Consumer und fachliche Regeln noch nicht
implementiert. Die folgende Semantik beschreibt den vorhandenen Entwurf.

## Schnittstelle

- Struktur: [EnrichedTransaction Avro](../src/main/avro/enriched-transaction.avsc).
- Geplanter Producer: Classification; geplanter Consumer: Persistence.
- Geplantes Topic: `enriched-transactions`.
- Namespace/Record: `yafs.events.EnrichedTransaction`.

## Fachliche Absicht

Die [gemeinsamen Buchungsfelder](transaction-mvp.md) werden aus Raw übernommen.

Eine normalisierte Buchung wird um Gegenparteinormalisierung, Kategorie und die
Kennzeichnung wiederkehrender Zahlungen ergänzt. Originale Buchungsinformationen
sollen nachvollziehbar bleiben. Raw und Enriched verwenden denselben
Buchungsschlüssel.

Das Schema allein definiert weder erlaubte Kategorien noch Prioritäten,
Fallbacks oder die Bedeutung einer unbekannten Wiederkehrklassifizierung.
Insbesondere bedeutet der Avro-Default `false` nicht automatisch, dass eine
Wiederkehrprüfung stattgefunden hat. `merchantNormalized` wird im bestehenden
Schema als zur Deduplizierung dienend beschrieben; das ist noch kein tragfähiger
fachlicher Dublettenschlüssel.

Die Bedeutung gemeinsamer Werte steht in der [Domäne](../../docs/domain.md).
Classification übernimmt Benutzer, Konto und den Zeilenhash aus Raw
unverändert. Diese Werte bilden den Buchungsschlüssel in
Persistence gemäß [ADR 0006](../../docs/decisions/0006-csv-row-hash.md).

## Noch festzulegen

- Regeln und Fallbacks aus [Spec 002](../../docs/specs/002-rule-based-classification/spec.md).
- Key, Reihenfolge, Consumer-Gruppen und Offset-/Commit-Verhalten.
- Replay bzw. erneute Klassifizierung derselben Buchung und deren Versionierung.
- Fehler- und Wiederholungsverhalten, gegebenenfalls separate Fehlerverträge.
- Idempotente Verarbeitung in Persistence. Die Schema Registry hat die Rückwärtskompatibilität des Schemas geprüft.

Es gibt noch keinen Implementierungs- oder Laufzeitnachweis für diese Garantien.
