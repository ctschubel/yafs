# Bestandsaufnahme am 17.11.2026

Diese Aufnahme beschreibt den Stand vor dem Refactoring. Die aktuellen
[Ingestion-Prüfnachweise](specs/001-csv-import/tasks.md#prüfnachweise) stehen
bei der Feature-Spec.

Grundlage: aktueller Arbeitsbaum einschließlich vorhandener uncommitteter
Änderungen. Diese Aufnahme ändert keinen Anwendungscode und behauptet keinen
erfolgreichen Ende-zu-Ende-Betrieb.

## Bereits gestaltet und vorhanden

| Bereich | Belegbarer Bestand | Grenze |
| --- | --- | --- |
| Projekt | Maven-Reactor mit Contracts und drei Services; Java-Compilerziel 17. | Kein Maven-Wrapper oder CI-Workflow im Repository vorhanden. |
| Ingestion | REST-Resource, Importservice, Parserinterface, Factory, gemeinsame CSV-Basis und zwei Bankparser. | CDI-/Kafka-Integration nicht nachgewiesen. |
| Modell | `UUID`, `LocalDate`, `BigDecimal`, Währung, Gegenpartei, Beschreibung und Quelle. | Kein Konto, Importkontext oder stabiler Buchungsschlüssel. |
| Contracts | Zwei Avro-Schemas mit Java-Codegenerierung. | Fachliche Semantik und Evolutionsprüfung waren bisher nicht vollständig festgelegt. |
| Tests | 8 Factory-, 7 DKB- und 9 Volksbank-Tests im Quellcode. | Keine Resource-, Importservice-, Quarkus-, Kafka- oder DB-Integrationstests vorhanden. |
| Classification | POM mit Spring Boot/Kafka/Avro/Actuator/Test-Abhängigkeiten. | Kein Anwendungscode oder Servicekonfiguration vorhanden. |
| Persistence | POM mit Spring Boot/Kafka/JPA/PostgreSQL/Elasticsearch/Avro. | Keine Entitäten, Migrationen, Consumer oder Anwendungskonfiguration. |
| Infrastruktur | Compose für einen Kafka-Broker mit ZooKeeper, Registry, AKHQ und PostgreSQL. Elasticsearch/Kibana über Profil `with-es`. | Keine Anwendungsservices, keine deklarativen Topics oder Migrationen enthalten. |

Quellen: [Root-POM](../pom.xml), [Ingest-POM](../services/ingest-service/pom.xml),
[Classification-POM](../services/classification-service/pom.xml),
[Persistence-POM](../services/persistence-service/pom.xml),
[Schema-Build](../contracts/pom.xml), [Compose](../infrastructure/docker-compose.yml).

## Befunde und Abweichungen vom Soll

| ID | Beobachtung und Nachweis | Konsequenz |
| --- | --- | --- |
| IST-01 | [AbstractCsvParser](../services/ingest-service/src/main/java/com/yafs/ingest/parsing/csv/AbstractCsvParser.java) setzt bei unlesbarem Datum `LocalDate.now()`; SMART-Datumsauflösung korrigiert ungültige Kalendertage. Direkt reproduziert. | Daten können gültig wirken, obwohl der Eingang ungültig war; strikte Validierung erforderlich. |
| IST-02 | Dieselbe Klasse fängt Fehler einzelner Records ab und überspringt sie. Bei fehlenden Pflichtspalten ergibt die geprüfte Datei null Transaktionen. `getHeaders()` wird nicht zur Prüfung verwendet. | Widerspricht dateiweiser Ablehnung; Header und Zeilen müssen vor Versand geprüft werden. |
| IST-03 | [Factory](../services/ingest-service/src/main/java/com/yafs/ingest/parsing/csv/CsvParserFactory.java) sucht Bankbegriffe im gesamten Inhalt und nimmt den ersten Treffer. | Volksbank-Datei mit `DKB` in einer Beschreibung kann als DKB erkannt werden. |
| IST-04 | [VolksbankCsvParser](../services/ingest-service/src/main/java/com/yafs/ingest/parsing/csv/VolksbankCsvParser.java) versucht nur `dd.MM.yy`. Ein vorhandener Test enthält `27.04.2026`, prüft dabei aber das Datum nicht. | Der Test kann trotz falschen Datums bestehen; unterstützte Profile und Datumsassertions fehlen. |
| IST-05 | [IngestionService](../services/ingest-service/src/main/java/com/yafs/ingest/domain/service/IngestionService.java) wertet die CompletionStage von `Emitter.send()` nicht aus und zählt sofort hoch; synchrone Fehler werden nur geloggt. | `imported` belegt keine Kafka-Bestätigung. |
| IST-06 | [TransactionResource](../services/ingest-service/src/main/java/com/yafs/ingest/resource/TransactionResource.java) gibt Erfolg mit dem Servicezähler zurück, bildet entkommende Exceptions pauschal auf 400 ab und baut JSON per Stringverkettung. | Fehlerklassifikation und korrektes JSON-Escaping sind nicht abgesichert. |
| IST-07 | Factory/Parser haben keine Bean-Annotation bzw. erkennbare Producer-Registrierung; der Service injiziert die Factory. Tests verwenden `new`. | CDI-Verdrahtung ist statisch unvollständig; tatsächliches Framework-Build-Ergebnis wurde hier nicht erhoben. |
| IST-08 | [Konfiguration](../services/ingest-service/src/main/resources/application.properties) verwendet `localhost:9092`; Compose veröffentlicht den für Hostclients vorgesehenen Listener als `localhost:29092`, intern `kafka:9092`. AKHQ und Ingest verwenden beide Hostport 8080. | Lokale Startkonfiguration benötigt Abgleich bzw. explizite Overrides. |
| IST-09 | [Parserbasis](../services/ingest-service/src/main/java/com/yafs/ingest/parsing/csv/AbstractCsvParser.java) erzeugt Zufalls-UUIDs und setzt EUR; [DKB-Parser](../services/ingest-service/src/main/java/com/yafs/ingest/parsing/csv/DkbCsvParser.java) liest die vorhandene Währungsspalte nicht. | Kein Wiederimportschutz, Kontobezug oder verlässlicher Umgang mit Fremdwährungsdateien. |
| IST-10 | Der Emitter sendet nur den Payload; Kafka-Key-Metadaten sind im Anwendungscode nicht gesetzt. | Die frühere Dokumentation `Key = transactionId` ist ein Ziel, kein Implementierungsnachweis. |
| IST-11 | Retry 3x, DLQ, JSON-Logging, Metriken, Tracing und Consumer-Contracttests waren im Architekturtext beschrieben. Code/Konfiguration belegt diese Zusagen nicht; Ingest nutzt ein Text-Logformat. | Als offene Ausgestaltung bzw. geplante Erweiterung führen, nicht als vorhandene Fähigkeit. |
| IST-12 | Die beiden Spring-Boot-Plugins besitzen keine explizite bzw. im Parent verwaltete Pluginversion; der Maven-Lauf warnt davor. | Build-Reproduzierbarkeit im Implementierungsplan behandeln. |

## Tatsächlich ausgeführte Prüfungen

### Parserprobe

Die aktuellen Modell-, Interface-, Factory- und Parserquellen wurden außerhalb
des Maven-Lifecycles in einem temporären Verzeichnis mit JDK 17 und dem lokal
vorhandenen Commons CSV 1.10.0 kompiliert und ausgeführt. Synthetische Volksbank-
Zeilen enthielten die vom Parser gelesenen Header und einen Betrag von `-27`.

| Eingabe / Fall | Beobachtetes Ergebnis |
| --- | --- |
| `15.05.26` | `2026-05-15` |
| `invalid` | Tagesdatum der Prüfung: `2026-11-17` |
| `15.05.2026` | Ebenfalls `2026-11-17`, kein korrektes Buchungsdatum |
| `31.02.26` | `2026-02-28` statt Ablehnung |
| Identische Zeile erneut parsen | Andere UUID |
| Volksbank-Datei mit `Transfer DKB` im Verwendungszweck; Factoryreihenfolge DKB, Volksbank | DKB ausgewählt |
| Nur `Buchungsdatum;Betrag (€)` als Header mit einer Datenzeile | Zeile wegen fehlender Spalten übersprungen; Ergebnisgröße 0 |

Zum Nachvollziehen Datum in einer gültigen Fixture ersetzen und
`new VolksbankCsvParser().parse(csv)` aufrufen; für die Erkennung
`new CsvParserFactory(List.of(new DkbCsvParser(), new VolksbankCsvParser()))`
verwenden. Dies ist eine gezielte Reproduktion, kein ausgeführter Regressionstest
im Projekt und kein Quarkus-/Kafka-Test.

### Maven

`mvn -o -pl services/ingest-service -am test` wurde erneut ausgeführt. Der Lauf
brach im Contracts-Modul bei `maven-resources-plugin:3.5.0` wegen nicht im
Offline-Cache vorhandener Plugin-Abhängigkeiten ab, unter anderem
`maven-filtering:3.5.0`. In diesem Lauf wurden keine Tests ausgeführt.

Vorhandene lokale Surefire-Berichte zeigen 24 Tests ohne Fehler. Sie stammen
aus einem früheren Lauf und sind kein Nachweis eines frischen erfolgreichen
Maven-Laufs für diese Bestandsaufnahme. Der aktuelle Offline-Abbruch ist ein
Umgebungsbefund, kein nachgewiesener Compiler- oder Testfehler im Projekt.

### Compose

`docker compose -f infrastructure/docker-compose.yml config --quiet` ist
erfolgreich. Compose meldet das veraltete, ignorierte Top-Level-Feld `version`.
Container wurden für diese Aufnahme nicht gestartet. Die Konfigurationsprüfung
belegt weder Servicebereitschaft noch Broker-/Registry-Erreichbarkeit.

### Dokumentation und Contracts

25 Markdown-Dateien wurden auf vorhandene lokale Linkziele, geschlossene
Codeblöcke, abschließende Zeilenumbrüche und Whitespace-Fehler geprüft. Die neue
OpenAPI-Datei ist als YAML lesbar; ihre internen Schema-Referenzen sind auflösbar
und die Import-Beispielantworten erfüllen ihre jeweiligen Schemas. Die beiden
vorhandenen Avro-Dateien sind als JSON lesbar und enthalten eindeutige Feldnamen.
`git diff --check` ist erfolgreich.

Ein vollständiger OpenAPI-Spezifikationsvalidator war nicht verfügbar; weder
API-Konformität zur Laufzeit noch Avro-Evolution werden durch diese statischen
Dokumentationsprüfungen nachgewiesen.

## Nächstes sinnvolles Inkrement

Die [Import-Spec](specs/001-csv-import/spec.md) mit Konto- und Buchungsidentität
konkretisieren, danach Parservalidierung, CDI-Verdrahtung und
bestätigten Kafka-Versand umsetzen. Erst anschließend die nachgelagerten
Featureentwürfe in ausführbare Pläne überführen. Die Reihenfolge und
Abhängigkeiten stehen in den [Importaufgaben](specs/001-csv-import/tasks.md).
