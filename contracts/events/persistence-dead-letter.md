# Persistence Dead-Letter Queue

Persistence veröffentlicht dauerhaft ungültige Records vom konfigurierten
Enriched-Topic als [DeadLetterRecord](dead-letter-record.md). Das Standard-Topic
für die Ausgabe lautet `enriched-transactions-persistence-dlq`. Der Kafka-Key
ist der String `<sourceTopic>:<sourcePartition>:<sourceOffset>`. Die
Consumer-Gruppe im Record ist die Gruppe, die den Eingangsrecord verarbeitet.

Die Ausgabe bewahrt Key, Payload und Header des Eingangsrecords unverändert
gemäß dem DeadLetterRecord-Vertrag auf. Die Fehlerbeschreibung enthält den
Grund ohne Originalbuchungsdaten oder Benutzerkennung. In Logs genügen
Fehlercode und Kafka-Position.

Der DLQ-Umschlag benötigt zusätzlichen Platz gegenüber dem Eingangsrecord.
Der Standard für DLQ-Producer und neu angelegte DLQ-Topics beträgt 2 MiB.
Das deckt Eingangsrecords im üblichen Kafka-Größenbereich von etwa 1 MiB
einschließlich Umschlag ab. Manuell verwaltete oder bereits vorhandene Topics
benötigen ein dazu passendes `max.message.bytes`. Bei größeren
Eingangsrecords sind Producer- und Topic-Limits entsprechend anzuheben.

| Fehlercode | Bedeutung |
| --- | --- |
| `INVALID_AVRO` | Dauerhaft unlesbare Kafka- oder Avro-Kodierung, fehlender Payload oder falscher Avro-Nachrichtentyp. |
| `MISSING_BOOKING_CONTEXT` | Fehlende oder leere Benutzer-ID oder eigene IBAN, etwa bei älteren Events. |
| `INVALID_TRANSACTION` | Ungültiger Kafka-Key, ungültige Buchungsdaten wie eine Benutzer-ID mit äußerem Leerraum oder ein in PostgreSQL nicht darstellbarer Wert. |

Der Eingangsrecord gilt nach einer vom Broker bestätigten DLQ-Veröffentlichung
als verarbeitet. Vorübergehende Probleme mit PostgreSQL, Kafka oder der
Schema Registry führen zu einer Wiederholung mit Wartezeit. Schlägt die
Veröffentlichung in der DLQ fehl, bleibt der Eingangsoffset ebenfalls offen.
Ein Neustart nach dem DLQ-Versand und vor dem Offset-Commit kann denselben
Eingangsrecord erneut in die DLQ schreiben. Die Eingangsposition und die
Consumer-Gruppe machen diese Wiederholung erkennbar.

Die lokale DLQ erbt die siebentägige Aufbewahrung aus der
[Compose-Konfiguration](../../infrastructure/docker-compose.yml).
Betrieb und Aufbewahrung in einer bereitgestellten Umgebung müssen den
Zugriff auf enthaltene Buchungsdaten berücksichtigen. Nach Prüfung können
korrigierte Events an das reguläre Enriched-Topic veröffentlicht werden.
