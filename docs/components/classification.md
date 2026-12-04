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

`config.KafkaConfiguration` verdrahtet den Kafka-Adapter mit Consumer,
Producer, Event-Codec und Klassifizierer. Der Adapter kennt die Topics
und übergibt den gelesenen Batch an die Verarbeitung. Der Consumer
übernimmt Subscription, Polling und Offset-Commit. Den Commit stößt er
nach erfolgreicher Rückkehr der Batch-Funktion an. Der Klassifizierer
verarbeitet eine einzelne Buchung anhand des lokal gelesenen Regelstands.

Spring startet den injizierten Kafka-Handler im `KafkaConsumerLifecycle`
auf einem eigenen Thread. Beim Schließen des Kontexts fordert der Bean
das Ende der Verarbeitung an und wartet begrenzt auf die Kafka-Clients.
