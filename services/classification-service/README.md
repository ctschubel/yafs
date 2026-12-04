# Classification Service

Classification verarbeitet `raw-transactions` und veröffentlicht
`enriched-transactions`. Dauerhaft ungültige Records gelangen in
`raw-transactions-classification-dlq`. Der mitgelieferte Regelstand enthält
neun Kategorien, 17 Regeln und drei Gegenpartei-Aliase. Anforderungen und
Prüfungen stehen in [Spec 002](../../docs/specs/002-rule-based-classification/spec.md).

## Lokal starten

Vom Projektstamm mit einem JDK ab Version 21 bauen. Das paketierte
Classification-Modul läuft ab Java 17.

```bash
docker compose -f infrastructure/docker-compose.yml up -d kafka schema-registry
mvn -pl services/classification-service -am package
java -jar services/classification-service/target/classification-service-1.0.0-SNAPSHOT.jar
```

Die Admin-API bindet an `127.0.0.1:8083`. Standardmäßig verwendet die
Anwendung Kafka unter `localhost:29092`, Schema Registry unter
`http://localhost:8081` und die Consumer-Gruppe `yafs-classification`.
Die Werte sind über Spring-Konfiguration änderbar.

| Spring-Einstellung | Bedeutung |
| --- | --- |
| `spring.kafka.bootstrap-servers` | Kafka-Adressen. |
| `yafs.classification.kafka.schema-registry-url` | Schema Registry. |
| `yafs.classification.kafka.consumer-group` | Consumer-Gruppe für gespeicherte Offsets. |
| `yafs.classification.kafka.raw-topic` | Eingangs-Topic. |
| `yafs.classification.kafka.enriched-topic` | Ausgabe-Topic. |
| `yafs.classification.kafka.dead-letter-topic` | Fehler-Topic. |
| `yafs.classification.config-file` | Optionale Startdatei. Alternativ `YAFS_CLASSIFICATION_CONFIG_FILE` setzen. |

## Regelstand verwalten

```bash
curl -i http://127.0.0.1:8083/api/v1/admin/classification/config
```

Der Abruf liefert den vollständigen Regelstand als JSON und seinen
`ETag`. Schreibzugriffe auf Kategorien, Regeln und Aliase verlangen
diesen Stand als `If-Match`. Die einzelnen Operationen und Fehlercodes
stehen im [OpenAPI-Vertrag](../../contracts/http/classification-admin.openapi.yaml).
Ein erfolgreicher Schreibzugriff aktiviert den neuen Stand lokal bis zur
nächsten Änderung oder bis zum Prozessende. Der JSON-Export kann als
Startdatei gesichert werden.

## Fehler und Wiederanlauf

Vorübergehende Registry-, Kafka-Metadaten- und Commit-Fehler werden
begrenzt wiederholt. Ein endgültiger Verarbeitungs- oder Versandfehler
beendet den Prozess mit Status 1. Beim lokalen Wiederanlauf den Dienst
mit derselben Consumer-Gruppe erneut starten. Für den fehlgeschlagenen
Batch stößt der Dienst keinen Commit an. Bereits veröffentlichte
Ausgaben können erneut entstehen.

Die lokale DLQ erbt die siebentägige Broker-Aufbewahrung aus Compose.
Für eine bereitgestellte Umgebung verwaltet der Kafka-Betrieb das Topic
und den Zugriff, weil DLQ-Records Originalbuchungsdaten enthalten können.
Der lokale ungesicherte Compose-Stack ist für synthetische Testdaten
vorgesehen. Näheres steht im [DLQ-Vertrag](../../contracts/events/classification-dead-letter.md).
