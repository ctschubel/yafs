# Aufgaben für Spec 003

Status – umgesetzt und geprüft. Akzeptanzkriterien und zugesagtes Verhalten stehen in der
[Spec](spec.md).

## 1. Buchungsmodell und Schnittstellen festlegen

- [x] Gespeicherte Eingabe- und Anreicherungsfelder, den zusammengesetzten
  Buchungsschlüssel, Betragspräzision und Speicherzeitpunkt festlegen.
  Das fachliche `TransactionRepository` mit Einfügen bei fehlendem Schlüssel,
  Einzelabruf und paginierter Liste definieren. PER-01, PER-02, PER-04.
- [x] Den OpenAPI-Vertrag für Einzelabruf und Liste unter `contracts/http/`
  entwerfen. Benutzerkontext, Kontobezug, Filter, Sortierung, Paginierung und
  Fehlerantworten festlegen. Den Eingang aus dem vorhandenen Enriched-Vertrag
  und den Fehlerausgang der DLQ spezifizieren. PER-05 bis PER-07.

## 2. PostgreSQL-Repository und Erststart umsetzen

- [x] Spring-Boot-Modul starten und die erste Flyway-Migration mit Tabelle,
  eindeutigem Buchungsschlüssel und benötigten Indizes einrichten. Der
  PostgreSQL-Adapter kapselt die Leseabfragen und den atomaren Insert mit
  `ON CONFLICT DO NOTHING`. Die Integrationstests prüfen das migrierte Schema.
  PER-01, PER-02, PER-04.
- [x] Mit Testcontainers Erststart und Neustart gegen PostgreSQL prüfen.
  Konkurrierende Inserts desselben Schlüssels, gleiche Hashes in verschiedenen
  Benutzer- oder Kontokontexten und Wiederimporte mit geänderter Kategorie
  abdecken. PER-01, PER-02, PER-04.

## 3. Kafka-Handler anbinden

- [x] Spring Kafkas `@KafkaListener` und den Confluent-Avro-Deserializer
  konfigurieren. Enriched-Events ins Buchungsmodell überführen. Der
  Spring-Kafka-Container bestätigt den Offset nach dem DB-Commit, auch bei
  einem Duplikat. PER-01 bis PER-03.
- [x] Startposition, Wiederanlauf, Backoff und DLQ umsetzen. Vorübergehende
  Infrastrukturfehler und dauerhaft ungültige Records unterscheiden. Mit
  Kafka und Schema Registry prüfen, wann der Offset offen bleibt und wann
  er fortgeschrieben wird. PER-03, PER-07.

## 4. REST und OpenAPI anbinden

- [x] Einzelabruf und paginierte Liste an das fachliche Repository anbinden.
  Benutzerkontext und Kontobezug auch bei gleichen Zeilenhashes prüfen.
  Filter, Sortierung und Fehlerfälle gegen den HTTP-Vertrag testen. PER-05.
- [x] Springdoc und Swagger UI wie bei Classification einrichten. Die
  generierte OpenAPI-Beschreibung mit dem zentralen HTTP-Vertrag abgleichen.
  PER-06.

## 5. Durchgängige Abnahme

- [x] Ein synthetisches Avro-Event über Kafka einspeisen, die gespeicherte
  Buchung über GET abrufen und danach dasselbe Event mit anderer Kategorie
  erneut senden. Einzelabruf und Liste zeigen weiterhin dieselbe Buchung mit
  ihrer zuerst gespeicherten Kategorie. PER-01, PER-02, PER-05.
- [x] Maven-Modultests und Paketierung ausführen, Prüfergebnisse festhalten
  und den Stand der Spec anhand von PER-01 bis PER-07 aktualisieren.

## Abhängigkeiten

Aufgabe 1 schafft die gemeinsame Grundlage. Danach können PostgreSQL,
Kafka und REST parallel bearbeitet werden. Kafka und REST können ihre
Anwendungslogik gegen das fachliche Repository-Interface prüfen. Ihre
Integration mit der echten Datenbank setzt Aufgabe 2 voraus. Aufgabe 5
prüft das Zusammenspiel aller drei Implementierungen.

## Prüfnachweise vom 06.12.2026

- `mvn -o -B -ntp test` war im vollständigen Reactor erfolgreich. Es liefen
  159 Tests einschließlich 38 Persistence-Tests. Der Reactor lief mit JDK 27
  und den Compilerzielen aus den POMs.
- `mvn -o -B -ntp -pl services/persistence-service -am -DskipTests package`
  erzeugte mit JDK 17 ein ausführbares Spring-Boot-JAR. Das Manifest enthält
  `JarLauncher` und die Persistence-Startklasse.
- Die Testcontainers-Tests belegen Flyway-Erststart und Neustart,
  konkurrierende Deduplizierung, exakte Beträge und historische Buchungstage.
  Auch Buchungsschlüssel mit 5.000 Zeichen langen Benutzer-IDs wurden geprüft.
- Der End-to-End-Test prüft Avro über Kafka bis zum lesenden HTTP-Endpunkt.
  Bei einem erzwungenen PostgreSQL-Commit-Fehler bleibt der Offset der
  betroffenen Partition offen, während die zweite Partition weiterarbeitet.
- Der Abschlussreview führte zu Regressionstests für ungültige Avro-Booleans,
  nicht kanonische Benutzer-IDs und DLQ-Records über 1 MiB. Der letzte
  Reactor-Lauf enthält diese Korrekturen und die positive Prüfung eines
  älteren Writer-Schemas ohne Klassifizierungsmetadaten.

## Umstellung auf JdbcClient am 07.12.2026

- [x] Den PostgreSQL-Adapter auf Spring `JdbcClient` umstellen und die
  JPA-Typen und das JPA-Repository entfernen. Das vorhandene Flyway-Schema
  trägt den atomaren Insert und die JDBC-Leseabfragen. PER-01 bis PER-05.
- [x] `mvn -o -B -ntp -pl services/persistence-service -am clean package`
  unter JDK 17 erfolgreich ausführen. Alle 39 Persistence-Tests bestanden.
  Die PostgreSQL-Tests prüfen unter anderem konkurrierende Deduplizierung,
  historische Daten, Filter, Sortierung, Seitenwechsel und Gesamtzahl.
  Der End-to-End-Test belegt die Wiederzustellung nach einem fehlgeschlagenen
  JDBC-Commit. Das ausführbare JAR enthält Spring JDBC.
