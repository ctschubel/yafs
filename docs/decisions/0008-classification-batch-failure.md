# ADR 0008: Classification bestätigt vollständig verarbeitete Kafka-Batches

Status – für Spec 002 beschlossen und umgesetzt.

## Entscheidungsgrund

Bei Classification kann ein Kafka-Ausgaberecord bereits bestätigt sein,
während eine spätere Ausgabe aus demselben Batch fehlschlägt. Die
Offset-Fortschreibung pro abgeschlossenem Batch vermeidet, dass der
Fehlerpfad eine teilweise verarbeitete Eingabe als abgeschlossen markiert.
Bei einem endgültigen Verarbeitungs- oder Versandfehler beendet sich die
Anwendung mit Fehlerstatus. Der Wiederanlauf nutzt die Kafka-Offsets der
Consumer-Gruppe.

Bei einem vorübergehenden Kafka-Ausfall bleibt der Dienst aktiv und
wiederholt den betroffenen Batch. Die Readiness meldet die Störung.
Die Commit-Grenze gilt bei jeder Wiederholung.

Die Alternative, für jeden erfolgreichen Eingangsrecord sofort den Offset
zu bestätigen, würde bei einem Abbruch weniger Records wiederholen. Die
gewählte Batch-Grenze nimmt mögliche Mehrfachausgaben in Kauf. Für
Enriched-Events sichert [ADR 0005](0005-deduplication-in-persistence.md)
die fachliche Eindeutigkeit in Persistence. DLQ-Records können anhand
ihrer ursprünglichen Kafka-Position wiedererkannt werden.

[Spec 002](../specs/002-rule-based-classification/spec.md) beschreibt den
Ablauf. Ein bestätigter DLQ-Versand schließt die Verarbeitung des
betreffenden Eingangsrecords ab.
