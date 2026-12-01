# YAFS-Architektur

Stand: 19.11.2026. Dieses Dokument beschreibt das bestehende Zielbild und grenzt
es vom belegbaren Implementierungsstand ab. Details der Prüfung stehen in der
[Bestandsaufnahme](current-state.md), Arbeitsregeln in der [Constitution](constitution.md).

## Ziel und fachlicher Umfang

YAFS demonstriert eine eventbasierte Verarbeitung von Bankumsätzen:
CSV einlesen, normalisieren, klassifizieren und dauerhaft speichern.
EUR ist der bisherige MVP-Scope. Benutzerverwaltung, UI, ML-basierte
Betrugserkennung und Multi-Currency-Verarbeitung sind bisher ausgeschlossen.
Eine Bank-API statt CSV ist eine mögliche spätere Eingangsquelle.

Elasticsearch/Kibana bleiben optional. Reporting, zusätzliche Alerts und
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
Classification (Spring Boot; nur Maven-Modul vorhanden)
    |    EnrichedTransaction
    v
Kafka: enriched-transactions
    |
    v
Persistence (Spring Boot; nur Maven-Modul vorhanden)
    |
    v
PostgreSQL (geplanter führender Datenbestand)
    |
    +--> Elasticsearch (optionaler abgeleiteter Index)
```

Die Stufen kommunizieren im Zielbild über Events, nicht über synchrone
Serviceaufrufe. Der HTTP-Import ist der bisherige externe Einstieg. PostgreSQL
ist als führender Datenspeicher vorgesehen. Kafka ermöglicht eine zeitlich
begrenzte Wiederverarbeitung innerhalb seiner Retention, ohne damit ein
vollständiges Event-Sourcing-System festzulegen.

| Komponente | Verantwortung | Bestehende Implementierung |
| --- | --- | --- |
| [Ingestion](components/ingestion.md) | Gewähltes CSV-Profil validieren, Buchungen normalisieren, stabile IDs vergeben und Raw-Events veröffentlichen. | DKB- und Volksbank-Import sowie Kafka-Veröffentlichung geprüft. |
| [Classification](components/classification.md) | Gegenpartei/Kategorie ergänzen; Wiederkehrerkennung noch zu präzisieren. | POM und Abhängigkeiten, keine Anwendung. |
| [Persistence](components/persistence.md) | Enriched-Events dauerhaft und wiederholbar sicher speichern. | POM und Abhängigkeiten, keine Anwendung. |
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

Maven-Abhängigkeiten belegen keine ausführbare Anwendung. Insbesondere sind
Spring-Boot-Startklassen und Migrationen noch nicht vorhanden. Die beiden
Spring-Boot-Pluginversionen sind derzeit nicht explizit verwaltet.

## Contracts und fachliche Bedeutung

- [RawTransaction](../contracts/events/raw-transaction.md) gehört zum Topic
  `raw-transactions`; [EnrichedTransaction](../contracts/events/enriched-transaction.md)
  zu `enriched-transactions` im Zielbild.
- Strukturelle Quelle sind die Avro-Dateien unter `contracts/src/main/avro/`.
  Datums- und Betragsstrings werden dadurch nicht automatisch fachlich validiert.
- Der [HTTP-Vertrag](../contracts/http/ingestion.openapi.yaml) beschreibt
  Benutzer-Header, Format, Validierungsfehler und bestätigte Publikationen.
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
Die noch geplante Datenbankeindeutigkeit beschreibt
[ADR 0005](decisions/0005-deduplication-in-persistence.md).
Die Fehlerstrategie für Consumer steht unter Q-10 im [Register](open-questions.md).

## Lokale Infrastruktur

[Compose](../infrastructure/docker-compose.yml) definiert einen Broker mit
ZooKeeper, Schema Registry, AKHQ und PostgreSQL. Elasticsearch/Kibana sind nur
mit dem Profil `with-es` enthalten. Die Datei enthält keine YAFS-Anwendungen,
keine expliziten Topic-Definitionen und keine fachlichen DB-Migrationen.

Containerinterner Kafka-Listener ist `kafka:9092`. Ingestion auf dem Host
verwendet `localhost:29092`, Schema Registry unter `localhost:8081` und
HTTP-Port 8082. AKHQ verwendet Port 8080.
Start- und Testbefehle stehen im [Ingest-README](../services/ingest-service/README.md).

## Speicherung, Betrieb und Prüfung

Ein relationaler Transaktionsbestand ist vorgesehen; verbindliche Typen,
Eindeutigkeit, Kontoidentität und Migrationen stehen noch aus. Das frühere
SQL-Beispiel ist keine vorhandene Migration. Eine Suchprojektion darf den
führenden PostgreSQL-Datenbestand nicht ersetzen.

Ingestion hat die Health-Erweiterung und eine eigene statische Health-Resource.
Der statische `UP`-Endpunkt prüft keine Pipeline. Textlogging ist konfiguriert;
JSON-Logging, Metriken, Tracing und Consumer-Observability sind offene
Erweiterungen. Spring-Actuator-Abhängigkeiten starten ohne Anwendung noch
keine Endpunkte.

Der Quarkus-Build, 26 Unit-Tests und der HTTP-Import gegen einen lokalen
Kafka- und Registry-Stack wurden erfolgreich geprüft. Der Test las Avro-Events
aus dem Topic zurück. [Prüfnachweise](specs/001-csv-import/tasks.md)

## Entscheidungen und nächstes Inkrement

Bestehende Grundlagen: [ADR 0001](decisions/0001-event-driven-pipeline.md),
[ADR 0002](decisions/0002-avro-contracts.md). Neue bestätigte Importregeln:
[ADR 0003](decisions/0003-import-validation-and-acknowledgement.md),
[ADR 0004](decisions/0004-account-scoped-deduplication.md),
[ADR 0005](decisions/0005-deduplication-in-persistence.md).

Der [CSV-Import](specs/001-csv-import/spec.md) ist bis Kafka umgesetzt.
[Klassifizierung](specs/002-rule-based-classification/spec.md)
und [Persistenz](specs/003-transaction-persistence/spec.md) sind nachgelagerte
Entwürfe. Kubernetes, CI/CD, komplexe Analytik und zusätzliche Infrastruktur
werden erst bei konkretem Bedarf ausgearbeitet.
