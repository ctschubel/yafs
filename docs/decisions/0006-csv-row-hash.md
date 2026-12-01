# ADR 0006: CSV-Zeilenhash als Buchungsschlüssel

Für das MVP am 19.11.2026 beschlossen.

## Kontext

Die geprüften DKB- und Volksbank-Beispiele liefern keine durchgängig nutzbare
Buchungsreferenz. In einem überlappenden Export kann dieselbe Buchung an einer
anderen Position stehen.

## Entscheidung

Ingestion bildet SHA-256 über den vollständigen CSV-Datensatz im Originaltext.
Die Eingabe ist der als UTF-8 kodierte Recordtext mit Trennzeichen,
Anführungszeichen und Leerzeichen. Der abschließende Datensatzumbruch entfällt.
Die Buchungs-ID ist der Hash als kleingeschriebener Hex-String mit 64 Zeichen.
Classification reicht sie unverändert an Persistence weiter.

PostgreSQL sichert das Tupel aus Benutzer-ID, Konto-ID und Zeilenhash als
eindeutigen Schlüssel ab. Derselbe Schlüssel führt beim erneuten Speichern
zu keiner Änderung. Unveränderte Zeilen liefern auch bei anderer Position
oder anderem Exportzeitraum dieselbe ID.

## Akzeptierte Einschränkung

Zwei echte Buchungen mit identischem CSV-Text für denselben Benutzer und dasselbe
Konto ergeben denselben Schlüssel. Im MVP bleibt dafür ein Datensatz gespeichert.
Ein geänderter CSV-Text derselben Buchung kann einen anderen Schlüssel ergeben.
Die frühere Anforderung, echt verschiedene, identisch exportierte Buchungen zu
erhalten, wird für das MVP zurückgestellt. Sobald ein solcher Fall auftritt,
greift die [offene Frage Q-11](../open-questions.md#für-später).

[ADR 0004](0004-account-scoped-deduplication.md) regelt die Zuordnung zu Benutzer
und Konto. [ADR 0005](0005-deduplication-in-persistence.md) regelt die Zuständigkeit
für die Deduplizierung.
