# Classification Service

Classification verarbeitet `raw-transactions` und veröffentlicht
`enriched-transactions`. Dauerhaft ungültige Records gelangen in
`raw-transactions-classification-dlq`. Der mitgelieferte Regelstand enthält
zwölf Kategorien, 28 Regeln und drei Gegenpartei-Aliase. Anforderungen und
Prüfungen stehen in [Spec 002](../../docs/specs/002-rule-based-classification/spec.md).

## Lokal starten

Für den gemeinsamen Start aller Dienste siehe [Docker Compose](../../README.md#lokal-mit-docker-compose).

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
| `yafs.classification.store` | Regelspeicher. Der Standard `memory` ist der derzeit verfügbare Adapter. |
| `yafs.classification.config-file` | Optionale Startdatei. Alternativ `YAFS_CLASSIFICATION_CONFIG_FILE` setzen. |

## OpenAPI und Swagger UI

Springdoc erzeugt die OpenAPI-Beschreibung aus dem Admin-Controller und
seinen JSON-Schemas. Bei laufendem Dienst stehen folgende lokale URLs bereit.

- [Swagger UI](http://127.0.0.1:8083/swagger-ui.html)
- [OpenAPI als JSON](http://127.0.0.1:8083/v3/api-docs)
- [OpenAPI als YAML](http://127.0.0.1:8083/v3/api-docs.yaml)

Zum Ausprobieren eines Schreibzugriffs zuerst über `GET /api/v1/admin/classification/config`
den aktuellen `ETag` abfragen und ihn einschließlich seiner Anführungszeichen
als `If-Match` mitsenden.

## Regelstand verwalten

```bash
curl -i http://127.0.0.1:8083/api/v1/admin/classification/config
```

Der Abruf liefert den vollständigen Regelstand als JSON und seinen
`ETag`. Schreibzugriffe auf Kategorien, Regeln und Aliase verlangen
diesen Stand als `If-Match`. Die versionierte Vertragsreferenz steht in
[classification-admin.openapi.yaml](../../contracts/http/classification-admin.openapi.yaml).
Ein erfolgreicher Schreibzugriff aktiviert den neuen Stand lokal bis zur
nächsten Änderung oder bis zum Prozessende. Der JSON-Export kann als
Startdatei gesichert werden.

Eine Händlerregel kann mehrere Suchphrasen abdecken. Für die Bedingung
reicht eine Phrase an Wortgrenzen im normalisierten Gegenparteinamen.
Auch `MARKT REWE` und `REWE MARKT` erfüllen daher die folgende Regel für
Lebensmittel. Die Regel kann als JSON-Body an
`POST /api/v1/admin/classification/rules` gesendet werden.

```json
{
  "id": "merchant-groceries",
  "categoryId": "groceries",
  "priority": 235,
  "counterpartyContainsPhrases": ["REWE", "ALDI NORD", "ALDI SÜD", "EDEKA"]
}
```

## Fehler und Wiederanlauf

Spring Kafka bestätigt die Offsets eines Batches, sobald dessen
Enriched- und DLQ-Ausgaben von Kafka bestätigt sind. Bei einem
vorübergehenden Kafka-Ausfall versucht der Dienst die Verbindung erneut.
Einen davon betroffenen Batch verarbeitet Spring Kafka nach einem
Backoff erneut. Ein fataler Verarbeitungs- oder Versandfehler beendet
den Prozess mit Status 1 nach einem begrenzten Shutdown.
Beim lokalen Wiederanlauf den Dienst mit derselben Consumer-Gruppe
erneut starten. Dabei können bereits veröffentlichte Ausgaben erneut
entstehen.

`/actuator/health/readiness` liefert HTTP 503 bei einem unerreichbaren
Eingangs-Topic oder während eines Batch-Retrys. Die Topic-Prüfung läuft
im Hintergrund mit zwei Sekunden Timeout und fünf Sekunden Abstand.
`/actuator/health/liveness` bleibt während eines Kafka-Ausfalls verfügbar.

Die lokale DLQ erbt die siebentägige Broker-Aufbewahrung aus Compose.
Für eine bereitgestellte Umgebung verwaltet der Kafka-Betrieb das Topic
und den Zugriff, weil DLQ-Records Originalbuchungsdaten enthalten können.
Der lokale ungesicherte Compose-Stack ist für synthetische Testdaten
vorgesehen. Näheres steht im [DLQ-Vertrag](../../contracts/events/classification-dead-letter.md).
