# Ingest Service

Der Ingest Service importiert EUR-Bankumsätze aus DKB- und
Volksbank-CSV-Dateien. Er verwendet das [gemeinsame Buchungsmodell](../../contracts/events/transaction-mvp.md)
und veröffentlicht Avro-Events auf `raw-transactions`.

## Lokal starten

Für den gemeinsamen Start aller Dienste siehe [Docker Compose](../../README.md#lokal-mit-docker-compose).

Aus dem Projektstamm mit JDK 21 oder höher, Maven und Docker Compose:

```bash
docker compose -f infrastructure/docker-compose.yml up -d kafka schema-registry
mvn -pl services/ingest-service -am package
java -jar services/ingest-service/target/quarkus-app/quarkus-run.jar
```

Der Service verwendet standardmäßig HTTP-Port 8082, Kafka unter
`localhost:29092` und Schema Registry unter `http://localhost:8081`.
`yafs.ingest.publish-timeout` begrenzt die Wartezeit auf Bestätigungen für
den gesamten Versand. Der Standardwert ist 30 Sekunden. Der HTTP-Body ist
standardmäßig auf 5 MiB begrenzt.

## Native Linux-Binary bauen

Das Maven-Profil `native` verwendet Quarkus Native Image. Mit Docker läuft
die Kompilierung im Mandrel-Builder für Java 25.

```bash
mvn -pl services/ingest-service -am package -Dnative -Dquarkus.native.container-build=true
./services/ingest-service/target/ingest-service-1.0.0-SNAPSHOT-runner
```

Das Binary verwendet die gleichen Importbefehle und Laufzeitoptionen wie der
JVM-Dienst. Der Native-Build führt die Unit-Tests in der JVM aus. Für die
Laufzeitprüfung das Binary starten und einen erfolgreichen Import, einen
Validierungsfehler sowie einen Kafka-Timeout prüfen.

## CSV importieren

```bash
curl -sS 'http://localhost:8082/api/v1/transactions/import?format=dkb' \
  -H 'X-User-Id: beispiel' \
  -H 'Content-Type: text/plain; charset=UTF-8' \
  --data-binary @export.csv
```

Für Volksbank-Exporte ist `format=voba` vorgesehen. Falls du die früher
vertauschte Formatzuordnung umgangen hast, stelle Aufrufe auf das Format
der exportierenden Bank um. Bei DKB muss der Vorspann die eigene IBAN in
der Zeile `Girokonto` enthalten. Volksbank liefert sie pro Buchung. Die
[CSV-Profile](../../docs/specs/001-csv-import/csv-profiles.md) beschreiben
Header, Datumsformate und Kontoermittlung.

- HTTP 200 enthält die Anzahl Kafka-bestätigter Events.
- HTTP 400 enthält den Validierungsfehler und die Zeilennummer, soweit bekannt.
  Der Import veröffentlicht in diesem Fall keine Events.
- HTTP 503 enthält getrennte Zähler für bestätigte, unbestätigte und
  noch nicht versuchte Events. Derselbe Export kann erneut gesendet werden.

Jede Buchung erhält einen SHA-256-Hash des vollständigen CSV-Datensatzes. Die
Position in der Datei spielt dabei keine Rolle. Persistence dedupliziert
in PostgreSQL über Benutzer, eigene IBAN und Hash.

Die Antwortschemas stehen im [HTTP-Vertrag](../../contracts/http/ingestion.openapi.yaml).
`GET /api/v1/transactions/health` meldet, ob die REST-Resource antwortet.
Quarkus Health liegt unter `/health`.

## Tests

```bash
mvn -pl services/ingest-service -am test
```

Die Tests verwenden synthetische CSV-Zeilen. Sie prüfen beide Bankprofile,
die Vorvalidierung, den Originaltext-Hash und simulierte Kafka-Bestätigungen.
