# Aufgaben für Spec 003

Status – geplant. Akzeptanzkriterien und zugesagtes Verhalten stehen in der
[Spec](spec.md).

## 1. Buchungsmodell und Schnittstellen festlegen

- [ ] Gespeicherte Eingabe- und Anreicherungsfelder, den zusammengesetzten
  Buchungsschlüssel, Betragspräzision und Speicherzeitpunkt festlegen.
  Das fachliche `BookingRepository` mit Einfügen bei fehlendem Schlüssel,
  Einzelabruf und paginierter Liste definieren. PER-01, PER-02, PER-04.
- [ ] Den OpenAPI-Vertrag für Einzelabruf und Liste unter `contracts/http/`
  entwerfen. Benutzerkontext, Kontobezug, Filter, Sortierung, Paginierung und
  Fehlerantworten festlegen. Den Eingang aus dem vorhandenen Enriched-Vertrag
  und den Fehlerausgang der DLQ spezifizieren. PER-05 bis PER-07.

## 2. PostgreSQL-Repository und Erststart umsetzen

- [ ] Spring-Boot-Modul starten und die erste Flyway-Migration mit Tabelle,
  eindeutigem Buchungsschlüssel und benötigten Indizes einrichten. Hibernate
  validiert das Schema. Spring Data JPA übernimmt die Leseabfragen. Der
  PostgreSQL-Adapter kapselt den atomaren Insert mit `ON CONFLICT DO NOTHING`.
  PER-01, PER-02, PER-04.
- [ ] Mit Testcontainers Erststart und Neustart gegen PostgreSQL prüfen.
  Konkurrierende Inserts desselben Schlüssels, gleiche Hashes in verschiedenen
  Benutzer- oder Kontokontexten und Wiederimporte mit geänderter Kategorie
  abdecken. PER-01, PER-02, PER-04.

## 3. Kafka-Handler anbinden

- [ ] Spring Kafkas `@KafkaListener` und den Confluent-Avro-Deserializer
  konfigurieren. Enriched-Events ins Buchungsmodell überführen. Der
  Spring-Kafka-Container bestätigt den Offset nach dem DB-Commit, auch bei
  einem Duplikat. PER-01 bis PER-03.
- [ ] Startposition, Wiederanlauf, Backoff und DLQ umsetzen. Vorübergehende
  Infrastrukturfehler und dauerhaft ungültige Records unterscheiden. Mit
  Kafka und Schema Registry prüfen, wann der Offset offen bleibt und wann
  er fortgeschrieben wird. PER-03, PER-07.

## 4. REST und OpenAPI anbinden

- [ ] Einzelabruf und paginierte Liste an das fachliche Repository anbinden.
  Benutzerkontext und Kontobezug auch bei gleichen Zeilenhashes prüfen.
  Filter, Sortierung und Fehlerfälle gegen den HTTP-Vertrag testen. PER-05.
- [ ] Springdoc und Swagger UI wie bei Classification einrichten. Die
  generierte OpenAPI-Beschreibung mit dem zentralen HTTP-Vertrag abgleichen.
  PER-06.

## 5. Durchgängige Abnahme

- [ ] Ein synthetisches Avro-Event über Kafka einspeisen, die gespeicherte
  Buchung über GET abrufen und danach dasselbe Event mit anderer Kategorie
  erneut senden. Einzelabruf und Liste zeigen weiterhin dieselbe Buchung mit
  ihrer zuerst gespeicherten Kategorie. PER-01, PER-02, PER-05.
- [ ] Maven-Modultests und Paketierung ausführen, Prüfergebnisse festhalten
  und den Stand der Spec anhand von PER-01 bis PER-07 aktualisieren.

## Abhängigkeiten

Aufgabe 1 schafft die gemeinsame Grundlage. Danach können PostgreSQL,
Kafka und REST parallel bearbeitet werden. Kafka und REST können ihre
Anwendungslogik gegen das fachliche Repository-Interface prüfen. Ihre
Integration mit der echten Datenbank setzt Aufgabe 2 voraus. Aufgabe 5
prüft das Zusammenspiel aller drei Implementierungen.
