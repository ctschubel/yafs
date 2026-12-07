# YAFS — Yet Another Finance Service

YAFS ist eine lokale Anwendung für die Verarbeitung und Analyse von
Bankumsätzen. Das Projekt verbindet CSV-Import, eventbasierte Verarbeitung,
Klassifizierung und dauerhafte Speicherung. Die Entwicklung folgt
Spec-Driven Development; Einstieg ist [AGENTS.md](AGENTS.md).

## Aktueller Stand

Stand 07.12.2026.

| Bereich | Stand |
| --- | --- |
| CSV-Import | DKB- und Volksbank-Import mit vollständiger Validierung, stabilem Hash und bestätigten Kafka-Sends. |
| Tests | Maven-Tests für Import, Classification und Persistence. Persistence-Integrationstests starten PostgreSQL, Kafka und Schema Registry mit Testcontainers. |
| Events | RawTransaction, EnrichedTransaction und DeadLetterRecord als Avro-Schemas mit Java-Codegenerierung. |
| Classification | Regelbasierte Verarbeitung mit Startkatalog, lokaler Admin-API und DLQ. |
| Persistence | Kafka-Consumer mit DLQ, idempotente Speicherung in PostgreSQL, Flyway und lesende REST-API mit Swagger UI. |
| Oberfläche | Benutzerübergreifende Umsatzliste mit Suche, Ausgaben-/Einnahmenfilter und sortierbaren Spalten, Auswertungen nach Kategorie, Gegenpartei oder Verwendungszweck und Monatsdiagramme mit ausblendbaren Kategorien. |
| Infrastruktur | Compose baut und startet alle drei YAFS-Dienste mit Kafka, ZooKeeper, Schema Registry, AKHQ und PostgreSQL. Elasticsearch und Kibana sind optional. |

Die Prüfnachweise stehen bei [Ingestion](docs/specs/001-csv-import/tasks.md),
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

## Lokal mit Docker Compose

Vom Projektstamm aus lassen sich die Anwendungen und ihre Infrastruktur
gemeinsam bauen und starten. Maven und Java 21 laufen dafür im Container.

```bash
docker compose -f infrastructure/docker-compose.yml up -d --build
docker compose -f infrastructure/docker-compose.yml ps
```

Ingestion ist unter `http://127.0.0.1:8082` erreichbar. Classification und
Persistence bieten Swagger UI auf Port 8083 beziehungsweise 8084. AKHQ ist
auf Port 8080 erreichbar. Persistence legt das Buchungsschema beim Start
mit Flyway an.

Die [Umsatzoberfläche](http://127.0.0.1:8085) startet ohne Anmeldung und
zeigt gespeicherte Buchungen aller Benutzer und Konten. Im Reiter **Monate**
lassen sich einzelne Ausgabenkategorien ausblenden. **Verwaltung** enthält
den Platzhalter für die spätere Regelbearbeitung. [Spec 005](docs/specs/005-umsatzoberflaeche/spec.md)

Eine synthetische DKB-Buchung importieren und über Persistence lesen:

```bash
curl -fsS 'http://127.0.0.1:8082/api/v1/transactions/import?format=dkb' \
  -H 'X-User-Id: yafs-smoke-test' \
  -H 'Content-Type: text/plain; charset=UTF-8' \
  --data-binary @- <<'CSV'
Girokonto;DE00000000000000000042
Buchungsdatum;Betrag (€);Umsatztyp;Zahlungspflichtige*r;Zahlungsempfänger*in;Verwendungszweck
15.05.26;-27,00;Ausgang;;REWE;Testkauf
CSV

curl -fsS 'http://127.0.0.1:8084/api/v1/transactions' \
  -H 'X-User-Id: yafs-smoke-test'
```

Der Import meldet `confirmed: 1`, wenn Kafka den Eingang bestätigt. Nach
der asynchronen Verarbeitung erscheint der Datensatz mit der Kategorie
`groceries`. Beim erneuten Import derselben Zeile für denselben Benutzer
bleibt die Buchung einmal gespeichert.

```bash
# Den lokalen Stack stoppen und die Datenvolumes behalten
docker compose -f infrastructure/docker-compose.yml down

# Optional Elasticsearch und Kibana ergänzen
docker compose -f infrastructure/docker-compose.yml --profile with-es up -d --build
```

## Build und Start auf dem Host

Für den Reactor wird JDK 21 oder höher benötigt. Ingestion verwendet Quarkus 4.
Contracts und Spring-Boot-Module kompilieren für Java 17.

```bash
# Importmodul einschließlich seiner Reactor-Abhängigkeiten testen
mvn -pl services/ingest-service -am test

# Persistence mit Testcontainers prüfen (Docker erforderlich)
mvn -pl services/persistence-service -am test

# Compose-Konfiguration prüfen
docker compose -f infrastructure/docker-compose.yml config --quiet

# Nur Infrastruktur starten
docker compose -f infrastructure/docker-compose.yml up -d kafka schema-registry akhq postgres
```

Hostprozesse nutzen den Kafka-Listener `localhost:29092`. Startbefehle und
Konfiguration stehen in den
READMEs für [Ingestion](services/ingest-service/README.md),
[Classification](services/classification-service/README.md) und
[Persistence](services/persistence-service/README.md).

Für die Frontend-Entwicklung mit Node 24 ab 24.12 im Verzeichnis
`frontend/` ausführen. Der Vite-Proxy verwendet die lokalen Dienste auf
Port 8084 (Persistence) und 8083 (Kategorien).

```bash
npm ci
npm test
npm run build
npm run dev
```

## Dokumentation

- [Dokumentationslandkarte](docs/README.md)
- [Constitution](docs/constitution.md), [Architektur](docs/architecture.md), [Domäne](docs/domain.md)
- [Contracts](contracts/README.md) und [offene Entscheidungen](docs/open-questions.md)
- [Importplan](docs/specs/001-csv-import/plan.md) und [Aufgaben](docs/specs/001-csv-import/tasks.md)
- [Klassifizierungs-Spec](docs/specs/002-rule-based-classification/spec.md)
- [Persistenz-Spec](docs/specs/003-transaction-persistence/spec.md)
- [Lessons Learned](docs/lessons-learned.md)
