# Persistence Service

Persistence liest `EnrichedTransaction` aus Kafka und speichert Buchungen
in PostgreSQL. Bei einer erneuten Lieferung derselben Buchung bleiben ihr
Inhalt und der erste Speicherzeitpunkt erhalten. Die HTTP-API liefert einzelne
Buchungen, Buchungslisten und benutzerübergreifende Auswertungen. Anforderungen
stehen in [Spec 003](../../docs/specs/003-transaction-persistence/spec.md)
und [Spec 005](../../docs/specs/005-umsatzoberflaeche/spec.md).

## Lokal starten

Für den gemeinsamen Start aller Dienste siehe [Docker Compose](../../README.md#lokal-mit-docker-compose).

Vom Projektstamm aus bauen. Persistence und Contracts benötigen mindestens
JDK 17. Für den gesamten Maven-Reactor ist JDK 21 erforderlich.

```bash
docker compose -f infrastructure/docker-compose.yml up -d kafka schema-registry postgres
mvn -pl services/persistence-service -am package -DskipTests
java -jar services/persistence-service/target/persistence-service-1.0.0-SNAPSHOT.jar
```

Beim Start prüft Flyway die Migrationshistorie und führt ausstehende
Migrationen aus. Der PostgreSQL-Adapter verwendet Spring `JdbcClient`.
Die lokale API bindet an
`127.0.0.1:8084`. Beim Einzelabruf und der Benutzerliste bestimmt der
Header `X-User-Id` die Benutzerkennung für die Auswahl.
Die API läuft im MVP ohne Authentifizierung. Der lokale Compose-Stack
ist für synthetische Testdaten vorgesehen.

| Spring-Einstellung | Standard |
| --- | --- |
| `server.address` | `127.0.0.1` |
| `server.port` | `8084` |
| `spring.datasource.url` | `jdbc:postgresql://localhost:5432/yafs` |
| `spring.datasource.username` | `yafs` |
| `spring.datasource.password` | Lokales PostgreSQL-Passwort aus [Compose](../../infrastructure/docker-compose.yml). |
| `spring.kafka.bootstrap-servers` | `localhost:29092` |
| `spring.kafka.listener.concurrency` | `1`. Bis zu einem Consumer pro Eingangs-Partition kann gleichzeitig arbeiten. |
| `yafs.persistence.kafka.schema-registry-url` | `http://localhost:8081` |
| `yafs.persistence.kafka.consumer-group` | `yafs-persistence` |
| `yafs.persistence.kafka.enriched-topic` | `enriched-transactions` |
| `yafs.persistence.kafka.dead-letter-topic` | `enriched-transactions-persistence-dlq` |
| `yafs.persistence.kafka.dead-letter-max-message-bytes` | `2097152` für Producer-Anfragen und neu angelegte DLQ-Topics. |

Die Werte lassen sich per Spring-Konfiguration überschreiben. Für ein
abweichendes Datenbankpasswort zum Beispiel `SPRING_DATASOURCE_PASSWORD`
setzen. Der lokale Broker legt das Eingangs-Topic bei Bedarf an. Spring Kafka
legt die DLQ bei aktiver Topic-Verwaltung mit 2 MiB Größenlimit an. Das
Producer-Limit beträgt ebenfalls 2 MiB. Bei bereits vorhandener oder separat
verwalteter DLQ muss deren `max.message.bytes` zum Producer-Limit passen.
Für eine zentrale Topic-Verwaltung kann `spring.kafka.admin.auto-create=false`
gesetzt werden. Dann stellt die Infrastruktur Eingangs- und Fehler-Topic bereit.

## OpenAPI und Swagger UI

Springdoc erzeugt die OpenAPI-Beschreibung aus dem Controller und seinen
JSON-Schemas. Bei laufendem Dienst stehen folgende lokale URLs bereit.

- [Swagger UI](http://127.0.0.1:8084/swagger-ui.html)
- [OpenAPI als JSON](http://127.0.0.1:8084/v3/api-docs)
- [OpenAPI als YAML](http://127.0.0.1:8084/v3/api-docs.yaml)

```bash
curl -H 'X-User-Id: synthetic-user' http://127.0.0.1:8084/api/v1/transactions
curl 'http://127.0.0.1:8084/api/v1/reporting/transactions?q=Wochenmarkt&uncategorizedOnly=true'
curl 'http://127.0.0.1:8084/api/v1/reporting/transaction-aggregates?groupBy=category&from=2026-05-01&to=2026-05-31'
```

Für den Einzelabruf sind der Zeilenhash im Pfad und `accountIban` als
Query-Parameter erforderlich. Die Reporting-Endpunkte durchsuchen die
Buchungen aller Benutzer. Konto, Datumsgrenzen, Suchtext und
Kategorieeinschränkung wirken gemeinsam. Die Datumsgrenzen schließen den
jeweiligen Buchungstag ein. Die Umsatzliste unterstützt zusätzlich `flow` (Ausgaben, alle, Einnahmen), `sortBy` und `order`. Filter und Sortierung gelten vor der Paginierung. Listen und Gruppen sind paginiert. Die
Auswertung liefert exakte Dezimalstrings für Eingänge,
signierte Ausgänge und Netto über alle Treffer. Details stehen im
[HTTP-Vertrag](../../contracts/http/persistence.openapi.yaml).

## Fehler und Wiederanlauf

Der Consumer bestätigt einen Record nach dem Datenbank-Commit oder nach dem
bestätigten Versand an die Dead Letter Queue (DLQ). Vorübergehende Fehler
führen zur Wiederholung mit Backoff. Beim Neustart mit derselben Gruppe
setzt der Consumer am bestätigten Stand fort. Eine neue Gruppe beginnt
am ältesten verfügbaren Offset. Die lokale DLQ erbt die siebentägige
Broker-Aufbewahrung aus Compose. Behandlung und Zugriff stehen im
[DLQ-Vertrag](../../contracts/events/persistence-dead-letter.md).

## Tests

Die Integrationstests benötigen Docker. Testcontainers startet Kafka,
Schema Registry und PostgreSQL für synthetische Testdaten auf dynamisch
zugewiesenen Ports.

```bash
mvn -pl services/persistence-service -am test
```

Der End-to-End-Test sendet ein Avro-Event und liest die Buchung per GET.
Er prüft den unveränderten Einzelabruf und die Liste nach einem Duplikat
mit anderer Kategorie. Ein erzwungener PostgreSQL-Commit-Fehler hält
den Kafka-Offset offen, bis der Wiederholungsversuch den Datensatz speichert.
