# YAFS — Yet Another Finance Service

YAFS ist ein Backend-Demonstrator für die Verarbeitung und Analyse von
Bankumsätzen. Das Projekt verbindet CSV-Import, eventbasierte Verarbeitung,
Klassifizierung und geplante dauerhafte Speicherung. Die Entwicklung folgt
Spec-Driven Development; Einstieg ist [AGENTS.md](AGENTS.md).

## Aktueller Stand

Stand 04.12.2026.

| Bereich | Stand |
| --- | --- |
| CSV-Import | DKB- und Volksbank-Import mit vollständiger Validierung, stabilem Hash und bestätigten Kafka-Sends. |
| Tests | Import- und Classification-Tests im Maven-Reactor sowie lokale Prüfungen mit Kafka und Schema Registry. |
| Events | RawTransaction, EnrichedTransaction und DeadLetterRecord als Avro-Schemas mit Java-Codegenerierung. |
| Classification | Regelbasierte Verarbeitung mit Startkatalog, lokaler Admin-API und DLQ. |
| Persistence | Spring-Boot-Maven-Modul vorbereitet; noch keine Consumer, Entitäten oder Migrationen. |
| Infrastruktur | Compose für Kafka, ZooKeeper, Registry, AKHQ und PostgreSQL; Elasticsearch/Kibana optional. Keine Anwendungsservices enthalten. |

Die Prüfnachweise stehen bei [Ingestion](docs/specs/001-csv-import/tasks.md)
und [Classification](docs/specs/002-rule-based-classification/tasks.md).

## Zielarchitektur

```text
CSV / HTTP
    → Ingestion (Quarkus)
    → Kafka: raw-transactions
    → Classification (Spring Boot)
    → Kafka: enriched-transactions
    → Persistence (Spring Boot, geplant)
    → PostgreSQL (geplanter führender Datenspeicher)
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

Persistente Deduplizierung folgt mit Spec 003. Details zur Importantwort und
den Profilen stehen in der [CSV-Import-Spec](docs/specs/001-csv-import/spec.md).

## Build und lokale Infrastruktur

Für den Reactor wird JDK 21 benötigt. Ingestion verwendet Quarkus 4.
Contracts und Spring-Boot-Module kompilieren für Java 17.
Ein Maven-Wrapper ist noch nicht vorhanden.

```bash
# Importmodul einschließlich seiner Reactor-Abhängigkeiten testen
mvn -pl services/ingest-service -am test

# Compose-Konfiguration prüfen
docker compose -f infrastructure/docker-compose.yml config --quiet

# Nur Infrastruktur starten
docker compose -f infrastructure/docker-compose.yml up -d

# Optional Elasticsearch und Kibana ergänzen
docker compose -f infrastructure/docker-compose.yml --profile with-es up -d
```

Compose startet keine YAFS-Anwendungen und legt noch kein fachliches
Datenbankschema an. Ein Kafka-Broker ist konfiguriert, kein Mehrbroker-Cluster.
Ingest verwendet Port 8082, Classification lokal Port 8083 und AKHQ
Port 8080. Hostclients nutzen den Kafka-Listener `localhost:29092`.
Startvoraussetzungen und Overrides stehen in den
READMEs für [Ingestion](services/ingest-service/README.md) und
[Classification](services/classification-service/README.md).

## Dokumentation

- [Dokumentationslandkarte](docs/README.md)
- [Constitution](docs/constitution.md), [Architektur](docs/architecture.md), [Domäne](docs/domain.md)
- [Contracts](contracts/README.md) und [offene Entscheidungen](docs/open-questions.md)
- [Importplan](docs/specs/001-csv-import/plan.md) und [Aufgaben](docs/specs/001-csv-import/tasks.md)
- [Klassifizierungs-Spec](docs/specs/002-rule-based-classification/spec.md)
- [Persistenzentwurf](docs/specs/003-transaction-persistence/spec.md)
- [Lessons Learned](docs/lessons-learned.md)

Ziel ist ein nachvollziehbarer Demonstrator mit überprüfbaren Backend-Mustern.
Für die vollständige Verarbeitung bis PostgreSQL ist Spec 003 vorgesehen.
