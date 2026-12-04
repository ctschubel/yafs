# Classification

Status – implementiert. Die Prüfnachweise stehen in den
[Aufgaben zu Spec 002](../specs/002-rule-based-classification/tasks.md).

## Verantwortung und Grenzen

RawTransaction konsumieren, Gegenparteien normalisieren, Kategorien zuordnen
und EnrichedTransaction veröffentlichen. Im ersten Inkrement verarbeitet
Classification jede Buchung anhand ihrer eigenen Felder und des aktiven
Regelstands. Die dauerhafte Buchungsspeicherung liegt bei Persistence.

## Ein- und Ausgänge

- Eingang: [RawTransaction](../../contracts/events/raw-transaction.md).
- Ausgang: [EnrichedTransaction](../../contracts/events/enriched-transaction.md).
- Fehlerausgang: [Classification-DLQ](../../contracts/events/classification-dead-letter.md).
- Administration: [CRUD für Kategorien, Regeln und Aliase](../../contracts/http/classification-admin.openapi.yaml).
- Fachliches Verhalten: [Spec 002](../specs/002-rule-based-classification/spec.md).

Das lokale Startkommando und die Konfiguration stehen im
[Service-README](../../services/classification-service/README.md).
Die Kafka-Verarbeitung hält den aktiven Stand im Arbeitsspeicher. Ein
Neustart lädt die Startdatei. Für den späteren PostgreSQL-Adapter ist
die Aktualisierung über `LISTEN`/`NOTIFY` vorgesehen.

## Java-Pakete

`ClassificationApplication` liegt im Basispaket `com.yafs.classification`.
Die REST-Controller liegen unter `appservices.rest`, die Modellobjekte
unter `model`. `domain` enthält die Schnittstellen für Regelaufbereitung
und fachliche Klassifizierung. `domain.impl` enthält die Implementierungen.

`config.KafkaConfiguration` verdrahtet den `ClassificationBatchListener`
aus `repository.impl` mit Producer, Event-Codec und Klassifizierer.
Der Listener verarbeitet Kafka-Records und wartet auf die Bestätigung
jeder Enriched- oder DLQ-Ausgabe und bestätigt anschließend den Batch
über Spring Kafka. Spring Kafka verwaltet Subscription, Polling und
Lifecycle. Der Klassifizierer verarbeitet eine einzelne Buchung anhand
des lokal gelesenen Regelstands.

`config.KafkaReadinessHealthIndicator` prüft das Eingangs-Topic im
Hintergrund. Bei einem vorübergehenden Kafka-Ausfall bleibt der Dienst
aktiv und meldet fehlende Readiness. Ein betroffener Batch wird mit
Backoff wiederholt. Bei einem fatalen Fehler löst der Error Handler
direkt den begrenzten Prozessabbruch über
`config.ClassificationKafkaShutdown` aus.
