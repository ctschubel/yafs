# 003: Transaktionen dauerhaft speichern

Status: fachlicher Entwurf aus dem bestehenden Architekturziel; keine
Implementierung und keine verbindliche Datenbankmigration.

## Ziel und Grenzen

EnrichedTransaction ausschließlich aus Kafka übernehmen und in PostgreSQL als
führendem Datenbestand ablegen. Benutzer-ID, eigene IBAN (`accountIban`) und
Zeilenhash aus dem Event bilden den eindeutigen Buchungsschlüssel. Die eigene
IBAN genügt im MVP als Kontobezug. Bei erneuter Lieferung desselben Schlüssels
bleiben Anzahl und Inhalt der gespeicherten Datensätze unverändert, auch bei
abweichender Anreicherung.

HTTP stellt einzelne Buchungen und eine Buchungsliste per GET bereit.
Elasticsearch und Reporting bleiben spätere Erweiterungen.

Die gespeicherte Buchung umfasst die ursprünglichen Eingabefelder für die
Klassifizierung, etwa Gegenpartei und Verwendungszweck, sowie die aktuelle
Anreicherung. Damit kann die spätere
[Neuklassifizierung nach Spec 004](../004-transaction-reclassification/spec.md)
dieselben Buchungsdaten erneut auswerten. Spec 004 beschreibt den gezielten
Korrekturablauf.

## Schnittstellen

- Eingang: [EnrichedTransaction](../../../contracts/events/enriched-transaction.md).
- Ergebnis: PostgreSQL-Datenbestand mit noch festzulegendem Schema.
- HTTP: Einzelabruf und Liste gespeicherter Buchungen im Benutzerkontext.
  Die API läuft im MVP ohne Authentifizierung. Der angegebene Benutzerkontext
  dient zur Auswahl der Buchungen. Eine spätere Authentifizierung ist auf
  Ebene einer vorgeschalteten Fassade vorgesehen.
- API-Dokumentation: Der HTTP-Vertrag wird vor der Implementierung unter
  `contracts/http/` festgelegt. Springdoc erzeugt die OpenAPI-Beschreibung aus
  den REST-Endpunkten. JSON, YAML und Swagger UI folgen dem
  [Classification-Modul](../../../services/classification-service/README.md#openapi-und-swagger-ui).
- Komponente: [Persistence](../../components/persistence.md).

## Kafka-Verarbeitung

Eine neue Consumer-Gruppe ohne bestätigten Offset startet am ältesten
verfügbaren Offset. Beim Wiederanlauf setzt sie ab dem zuletzt bestätigten
Stand fort. Ein gültiger Record wird erst nach dem Commit der
Datenbanktransaktion bestätigt. Das gilt auch für ein erfolgreich
verarbeitetes Duplikat.

Bei vorübergehenden PostgreSQL- oder Schema-Registry-Ausfällen bleibt der
betroffene Offset offen und die Verarbeitung wird mit Wartezeit wiederholt.
Dauerhaft ungültige Records, etwa ältere Events ohne Benutzer-ID oder eigene
IBAN, gehen in eine Dead Letter Queue (DLQ). Erst eine bestätigte
Veröffentlichung in der DLQ schließt die Verarbeitung des Eingangsrecords ab.

## Vorgeschlagene Akzeptanzkriterien

| ID | Entwurf | Noch erforderlich |
| --- | --- | --- |
| PER-01 | Ein gültiges Enriched-Event wird mit seinen ursprünglichen Buchungswerten einschließlich der Klassifizierungseingaben und mit der zugehörigen Anreicherung gespeichert. | Datenmodell, Typen, Präzision und Migration. |
| PER-02 | Erneute Verarbeitung desselben Tupels aus Benutzer-ID, eigener IBAN und Zeilenhash schließt erfolgreich ab. Sie lässt den vorhandenen Datensatz auch bei abweichender Anreicherung unverändert. Derselbe Hash in einem anderen Benutzer- oder Kontokontext bildet einen eigenen Schlüssel. | DB-Constraint und Tests für parallele Zustellung und Wiederimport mit geänderter Kategorie. Hash-Semantik und MVP-Grenze stehen in [ADR 0006](../../decisions/0006-csv-row-hash.md). |
| PER-03 | Ein DB-Fehler führt nicht zur erfolgreichen Offset-Bestätigung eines ungespeicherten Datensatzes. Wiederholung nach Absturz ist sicher. | Commit-/Fehlerstrategie und Ausfalltests. |
| PER-04 | Benutzer, eigene IBAN, Buchungstag, Betragsvorzeichen und Anreicherung bleiben nachvollziehbar. | Separate Verarbeitungszeit und Datenbanktypen. |
| PER-05 | HTTP bietet den Abruf einer einzelnen Buchung und einer Liste für den jeweiligen Benutzer. Kafka ist der einzige Schreibweg für Buchungen im MVP. | HTTP-Contract mit Benutzerkontext, Ressourcenpfaden, Filtern und Paginierung. |
| PER-06 | Die laufende Anwendung stellt die generierte OpenAPI-Beschreibung in JSON und YAML sowie Swagger UI bereit. Die beiden GET-Operationen entsprechen dem HTTP-Vertrag. | Generierte Beschreibung gegen den zentralen HTTP-Vertrag prüfen. |
| PER-07 | Der Consumer setzt nach einem Neustart ab dem bestätigten Stand fort. Die Eingangsposition eines dauerhaft ungültigen Events wird erst nach bestätigter DLQ-Veröffentlichung fortgeschrieben. | Integrationstests mit Ausfall von PostgreSQL, Schema Registry und DLQ-Veröffentlichung. |

Vorgeschlagene Umsetzung für PER-02 ist ein eindeutiger Schlüssel in
PostgreSQL und ein atomarer Insert mit `ON CONFLICT DO NOTHING` für diesen
Schlüssel. Die Datenbank sichert die Eindeutigkeit bei konkurrierenden
Inserts. Gezielte Änderungen an der Anreicherung sind Gegenstand von Spec 004.

## Datenbankschema und Migrationen

PostgreSQL wird durch die Infrastruktur bereitgestellt. Beim regulären Start
führt Persistence mit Flyway ausstehende versionierte SQL-Migrationen aus,
bevor der Dienst Events verarbeitet oder Buchungen ausliefert. Die erste
Migration legt die Buchungstabelle, den eindeutigen Buchungsschlüssel und die
benötigten Indizes an. Hibernate validiert das Schema gegen das JPA-Modell.

Die SQL-Typen, Betragspräzision und der Inhalt der ersten Migration werden im
technischen Plan festgelegt. Siehe Q-09 im
[Fragenregister](../../open-questions.md). Die Aufbewahrungsdauer gespeicherter
Buchungen ist offen.

Der vorhandene PostgreSQL-Container und die JPA-Abhängigkeit sind Voraussetzungen,
aber kein Nachweis existierender Tabellen oder einer Speicherpipeline.

## Integrationsprüfungen

Die Integrationstests starten ihre Infrastruktur mit Testcontainers und
verwenden synthetische Buchungen. Auf einer frischen PostgreSQL-Instanz laufen
dieselben Flyway-Migrationen wie beim regulären Anwendungsstart.

- PER-01, PER-02 und PER-04 prüfen das Datenbankschema, die gespeicherten Werte,
  konkurrierende Inserts und einen Wiederimport mit geänderter Kategorie.
- PER-03 und PER-07 prüfen mit Kafka und Confluent Schema Registry die
  Wiederzustellung nach einem fehlgeschlagenen DB-Commit, den Wiederanlauf
  anhand bestätigter Offsets und die DLQ-Veröffentlichung.
- PER-05 und PER-06 prüfen den Einzelabruf, die Liste im Benutzerkontext und
  die generierte OpenAPI-Beschreibung gegen den HTTP-Vertrag.
