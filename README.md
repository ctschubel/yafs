# YAFS — Yet Another Finance Service

YAFS ist ein Backend-Demonstrator für die Verarbeitung und Analyse von
Bankumsätzen. Das Projekt verbindet CSV-Import, eventbasierte Verarbeitung,
Klassifizierung und dauerhafte Speicherung. Die Entwicklung folgt
Spec-Driven Development; Einstieg ist [AGENTS.md](AGENTS.md).

## Aktueller Stand

Stand 06.12.2026.

| Bereich | Stand |
| --- | --- |
| CSV-Import | DKB- und Volksbank-Import mit vollständiger Validierung, stabilem Hash und bestätigten Kafka-Sends. |
| Tests | Maven-Tests für Import, Classification und Persistence. Persistence-Integrationstests starten PostgreSQL, Kafka und Schema Registry mit Testcontainers. |
| Events | RawTransaction, EnrichedTransaction und DeadLetterRecord als Avro-Schemas mit Java-Codegenerierung. |
| Classification | Regelbasierte Verarbeitung mit Startkatalog, lokaler Admin-API und DLQ. |
| Persistence | Kafka-Consumer mit DLQ, idempotente Speicherung in PostgreSQL, Flyway und lesende REST-API mit Swagger UI. |
| Infrastruktur | Compose für Kafka, ZooKeeper, Registry, AKHQ und PostgreSQL; Elasticsearch/Kibana optional. Keine Anwendungsservices enthalten. |

Die Prüfnachweise stehen bei [Ingestion](docs/specs/001-csv-import/tasks.md)
[Classification](docs/specs/002-rule-based-classification/tasks.md) und
[Persistence](docs/specs/003-transaction-persistence/tasks.md).

## Zielarchitektur

```text
CSV / HTTP
    → Ingestion (Quarkus)
    → Kafka: raw-transactions
    → Classification (Spring Boot)
    → Kafka: enriched-transactions
    → Persistence (Spring Boot, REST-Lesezugriff)
    → PostgreSQL (führender Datenspeicher)
    → optionaler Elasticsearch-Index
```

## Beschlossenes Importverhalten

Der Aufrufer übergibt die Benutzer-ID als Pflicht-Header. Jeder Import erhält
zusätzlich einen eindeutigen Kontobezug. Das MVP akzeptiert nur Buchungen in
EUR. Die gesamte Datei wird vor dem ersten Versand geprüft. Ungültige
Buchungszeilen führen zur Ablehnung. Nur ausdrücklich erkannte Informationszeilen
werden ignoriert. Der Aufrufer gibt das CSV-Format an. Wiederholte
Veröffentlichungen sind zulässig. Unveränderte CSV-Zeilen ergeben denselben
SHA-256-Hash. Pro Benutzer, Konto und Hash bleibt der bestehende Datensatz
bei erneuter Lieferung unverändert.
Erfolg bedeutet bestätigte Kafka-Veröffentlichung.

Persistente Deduplizierung und Lesezugriff sind in
[Spec 003](docs/specs/003-transaction-persistence/spec.md) beschrieben.
Details zur Importantwort und den Profilen stehen in der
[CSV-Import-Spec](docs/specs/001-csv-import/spec.md).

## Build und lokale Infrastruktur

Für den Reactor wird JDK 21 benötigt. Ingestion verwendet Quarkus 4.
Contracts und Spring-Boot-Module kompilieren für Java 17.
Ein Maven-Wrapper ist noch nicht vorhanden.

```bash
# Importmodul einschließlich seiner Reactor-Abhängigkeiten testen
mvn -pl services/ingest-service -am test

# Persistence mit Testcontainers prüfen (Docker erforderlich)
mvn -pl services/persistence-service -am test

# Compose-Konfiguration prüfen
docker compose -f infrastructure/docker-compose.yml config --quiet

# Nur Infrastruktur starten
docker compose -f infrastructure/docker-compose.yml up -d

# Optional Elasticsearch und Kibana ergänzen
docker compose -f infrastructure/docker-compose.yml --profile with-es up -d
```

Compose stellt die Infrastruktur mit einem Kafka-Broker bereit. Persistence
legt beim Start das Buchungsschema mit Flyway an. Ingestion verwendet Port
8082, Classification lokal Port 8083, Persistence lokal Port 8084 und AKHQ
Port 8080. Hostclients nutzen den Kafka-Listener `localhost:29092`.
Startvoraussetzungen und Overrides stehen in den
READMEs für [Ingestion](services/ingest-service/README.md),
[Classification](services/classification-service/README.md) und
[Persistence](services/persistence-service/README.md).

## Dokumentation

- [Dokumentationslandkarte](docs/README.md)
- [Constitution](docs/constitution.md), [Architektur](docs/architecture.md), [Domäne](docs/domain.md)
- [Contracts](contracts/README.md) und [offene Entscheidungen](docs/open-questions.md)
- [Importplan](docs/specs/001-csv-import/plan.md) und [Aufgaben](docs/specs/001-csv-import/tasks.md)
- [Klassifizierungs-Spec](docs/specs/002-rule-based-classification/spec.md)
- [Persistenz-Spec](docs/specs/003-transaction-persistence/spec.md)
- [Lessons Learned](docs/lessons-learned.md)
