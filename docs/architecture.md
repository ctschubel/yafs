# YAFS-Architektur

Stand: 07.12.2026. Die [Bestandsaufnahme](current-state.md) hält den früheren
Stand fest. Arbeitsregeln stehen in der [Constitution](constitution.md).

## Ziel und fachlicher Umfang

YAFS demonstriert eine eventbasierte Verarbeitung von Bankumsätzen:
CSV einlesen, normalisieren, klassifizieren und dauerhaft speichern.
EUR ist der bisherige MVP-Scope. Benutzerverwaltung, ML-basierte
Betrugserkennung und Multi-Currency-Verarbeitung sind bisher ausgeschlossen.
Eine Bank-API statt CSV ist eine mögliche spätere Eingangsquelle.

Die lokale Weboberfläche liest Umsätze aller Benutzer und Konten über die
HTTP-API von Persistence. PostgreSQL filtert und gruppiert die gespeicherten
Buchungen. Der Verwaltungsreiter ist für die spätere Regelbearbeitung über
die Admin-API von Classification vorgesehen. [Spec 005](specs/005-umsatzoberflaeche/spec.md)

Elasticsearch/Kibana bleiben optional. Zusätzliche Alerts und
Benachrichtigungen sind Erweiterungsideen ohne verbindlichen Contract.

## Zielbild und Verantwortungen

```text
CSV / HTTP
    |
    v
Ingestion (Quarkus; lokal bis Kafka geprüft)
    |    RawTransaction
    v
Kafka: raw-transactions
    |
    v
Classification (Spring Boot)
    |    EnrichedTransaction
    v
Kafka: enriched-transactions
    |
    v
Persistence (Spring Boot, REST-Lesezugriff)
    |
    v
PostgreSQL (führender Datenbestand)
    |
    +--> Elasticsearch (optionaler abgeleiteter Index)
```

Die Stufen kommunizieren über Kafka-Events. HTTP bietet den CSV-Import bei
Ingestion und den Lesezugriff bei Persistence. Kafka ermöglicht eine zeitlich
begrenzte Wiederverarbeitung innerhalb seiner Aufbewahrungsfrist.

| Komponente | Verantwortung | Bestehende Implementierung |
| --- | --- | --- |
| [Ingestion](components/ingestion.md) | Gewähltes CSV-Profil validieren, Buchungen normalisieren, stabile IDs vergeben und Raw-Events veröffentlichen. | DKB- und Volksbank-Import sowie Kafka-Veröffentlichung geprüft. |
| [Classification](components/classification.md) | Gegenpartei und Kategorie pro Buchung anhand ihrer Felder und des aktiven Regelstands ergänzen. | Kafka-Verarbeitung, In-Memory-Regelstand, lokale Admin-API und DLQ. |
| [Persistence](components/persistence.md) | Enriched-Events idempotent speichern und Buchungen lesen. | Spring Kafka, PostgreSQL, Flyway und GET-Schnittstelle mit OpenAPI. |
| [Oberfläche](specs/005-umsatzoberflaeche/spec.md) | Umsätze ansehen, durchsuchen und auswerten. | Vue 3, TypeScript und Vite. Nginx liefert die statischen Dateien aus und leitet API-Aufrufe unter demselben Ursprung weiter. [ADR 0009](decisions/0009-umsatzoberflaeche-vue.md) |
| [Contracts](../contracts/README.md) | Gemeinsame Eventstrukturen und Schnittstellensemantik. | Avro-Schemas/Codegenerierung; HTTP-Vertrag und Event-Semantik. |

Benutzer, Konto und Zeilenhash bleiben über die Eventstufen erhalten.
Persistence sichert die Eindeutigkeit dieses Schlüssels in PostgreSQL gemäß
[ADR 0006](decisions/0006-csv-row-hash.md).
Ingestion darf die Buchung bei einem Wiederimport erneut veröffentlichen.

## Technische Ausgangsbasis

Die folgenden Versionen sind aus den aktuellen POMs bzw. Compose übernommen;
sie stellen keine Aussage über aktuelle Empfehlungen oder verfügbare Updates dar.

| Bereich | Konfiguration |
| --- | --- |
| Build | Maven-Multimodul mit Parent und Contracts plus drei Services; kein Wrapper. |
| Java | Compilerziel 21 für Ingestion und 17 für Contracts und Spring-Boot-Module. |
| Quarkus | 4.0.1 für Ingestion. JVM unter Java 21 und natives Linux-Binary mit Mandrel für Java 25 geprüft. |
| Spring Boot | 3.2.0 für Classification und Persistence. |
| Avro | 1.12.2 mit Java-Generierung im Contracts-Modul. |
| Kafka-Client | 4.2.2 über den Quarkus-BOM für Ingestion. 3.6.0 für die Spring-Boot-Module. |
| Confluent | 7.5.0 im Parent und für Broker/ZooKeeper/Registry-Images. |
| CSV | Apache Commons CSV 1.10.0. |
| Speicherung | PostgreSQL 15 als Compose-Image. |
| Optionale Suche | Elasticsearch/Kibana 8.10.0. |

Classification und Persistence sind als ausführbare Spring-Boot-JARs paketiert.

## Contracts und fachliche Bedeutung

- [RawTransaction](../contracts/events/raw-transaction.md) verwendet das Topic
  `raw-transactions`. [EnrichedTransaction](../contracts/events/enriched-transaction.md)
  verwendet `enriched-transactions`.
- Strukturelle Quelle sind die Avro-Dateien unter `contracts/src/main/avro/`.
  Datums- und Betragsstrings werden dadurch nicht automatisch fachlich validiert.
- Der [HTTP-Vertrag](../contracts/http/ingestion.openapi.yaml) beschreibt
  Benutzer-Header, Format, Validierungsfehler und bestätigte Publikationen.
- Der [Persistence-HTTP-Vertrag](../contracts/http/persistence.openapi.yaml)
  beschreibt Einzelabruf und Buchungsliste im Benutzerkontext sowie die
  benutzerübergreifende Reporting-API.
- Der [Buchungsvertrag](../contracts/events/transaction-mvp.md) definiert
  die gemeinsamen Felder. `bookingDate` ist ein Datum ohne Uhrzeit.
- Der Zeilenhash dient als Kafka-Key. Die Schema Registry hat bestätigt, dass
  die neuen Schema-Versionen frühere Events lesen können.

## Validierung, Zustellung und Fehler

Ingestion validiert die gesamte Datei vor dem ersten Send. Die
[Importregeln](decisions/0003-import-validation-and-acknowledgement.md)
definieren HTTP 400 für Validierungsfehler und HTTP 503 mit Teilzählern
bei Kafka-Fehlern. Ein erneuter Import verwendet denselben Zeilenhash.
Bereits bestätigte Sends bleiben bei einem späteren Sendefehler bestehen.
Die Datenbankeindeutigkeit folgt
[ADR 0005](decisions/0005-deduplication-in-persistence.md).
Classification bestätigt fertig verarbeitete Batches nach dem Kafka-Versand
und leitet ungültige Records an die DLQ. Der Batch-Abbruch ist in
[ADR 0008](decisions/0008-classification-batch-failure.md) dokumentiert.
Persistence bestätigt einzelne Eingangsrecords nach dem Datenbank-Commit
oder nach bestätigtem Versand an die
[Persistence-DLQ](../contracts/events/persistence-dead-letter.md).

## Lokale Infrastruktur

[Compose](../infrastructure/docker-compose.yml) startet alle drei YAFS-Dienste
mit einem Kafka-Broker, ZooKeeper, Schema Registry, AKHQ und PostgreSQL.
Die drei Anwendungsimages beziehen ihre Artefakte aus demselben Maven-Build
im [Dockerfile](../infrastructure/Dockerfile). Healthchecks geben Kafka,
Schema Registry und PostgreSQL für ihre abhängigen Dienste frei.
Persistence migriert das Datenbankschema beim Start. Elasticsearch und
Kibana werden über das Profil `with-es` gestartet.

Im Compose-Netz verwenden die Dienste `kafka:9092` und
`http://schema-registry:8081`. Persistence verbindet sich mit `postgres:5432`.
Hostprozesse verwenden Kafka unter `localhost:29092` und Schema Registry
unter `localhost:8081`. Compose veröffentlicht die Anwendungsports 8082
bis 8084 und die Oberfläche auf Port 8085 am Loopback-Interface. Die
Oberfläche fragt die Kategorienamen optional bei Classification ab und kann
die gespeicherten Kategorien auch anhand der ID anzeigen. [Lokaler Start](../README.md#lokal-mit-docker-compose)

## Speicherung, Betrieb und Prüfung

Flyway legt den relationalen Buchungsbestand an. PostgreSQL sichert den
vollständigen Buchungsschlüssel auch bei paralleler Verarbeitung.
Elasticsearch bleibt eine mögliche abgeleitete Suchprojektion.

Ingestion hat die Health-Erweiterung und eine eigene statische Health-Resource.
Der statische `UP`-Endpunkt prüft keine Pipeline. Textlogging ist konfiguriert;
JSON-Logging, Tracing und eine vertiefte Consumer-Observability sind offene
Erweiterungen.

Der Quarkus-Build, 26 Unit-Tests und der HTTP-Import gegen einen lokalen
Kafka- und Registry-Stack wurden erfolgreich geprüft. Der Test las Avro-Events
aus dem Topic zurück. [Prüfnachweise](specs/001-csv-import/tasks.md)

Die Persistence-Integrationstests prüfen Schema-Migration, Wiederzustellung,
Leseschnittstelle und die Fortsetzung anderer Partitionen bei einem
Datenbankfehler. [Prüfnachweise](specs/003-transaction-persistence/tasks.md)

## Entscheidungen und nächstes Inkrement

Bestehende Grundlagen: [ADR 0001](decisions/0001-event-driven-pipeline.md),
[ADR 0002](decisions/0002-avro-contracts.md). Neue bestätigte Importregeln:
[ADR 0003](decisions/0003-import-validation-and-acknowledgement.md),
[ADR 0004](decisions/0004-account-scoped-deduplication.md),
[ADR 0005](decisions/0005-deduplication-in-persistence.md).

Der [CSV-Import](specs/001-csv-import/spec.md), die
[Klassifizierung](specs/002-rule-based-classification/spec.md) und die
[Persistenz](specs/003-transaction-persistence/spec.md) bilden die
Speicherpipeline. Die [gezielte Neuklassifizierung](specs/004-transaction-reclassification/spec.md)
ist als Folgefeature beschrieben.
