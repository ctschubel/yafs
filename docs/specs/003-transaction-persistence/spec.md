# 003: Transaktionen dauerhaft speichern

Status: fachlicher Entwurf aus dem bestehenden Architekturziel; keine
Implementierung und keine verbindliche Datenbankmigration.

## Ziel und Grenzen

EnrichedTransaction in PostgreSQL als führendem Datenbestand ablegen und die
Benutzerzuordnung erhalten. Benutzer, Konto und der Zeilenhash aus dem Event
bilden den eindeutigen Buchungsschlüssel. Bei erneuter Lieferung desselben
Schlüssels bleiben Anzahl und Inhalt der gespeicherten Datensätze unverändert.
Elasticsearch bleibt eine optionale spätere Projektion; Reporting-Endpunkte
und ein UI sind hier noch nicht spezifiziert.

Die gespeicherte Buchung umfasst die ursprünglichen Eingabefelder für die
Klassifizierung, etwa Gegenpartei und Verwendungszweck, sowie die aktuelle
Anreicherung. Damit kann die spätere
[Neuklassifizierung nach Spec 004](../004-transaction-reclassification/spec.md)
dieselben Buchungsdaten erneut auswerten. Spec 004 beschreibt den gezielten
Korrekturablauf.

## Schnittstellen

- Eingang: [EnrichedTransaction](../../../contracts/events/enriched-transaction.md).
- Ergebnis: PostgreSQL-Datenbestand mit noch festzulegendem Schema.
- Komponente: [Persistence](../../components/persistence.md).

## Vorgeschlagene Akzeptanzkriterien

| ID | Entwurf | Noch erforderlich |
| --- | --- | --- |
| PER-01 | Ein gültiges Enriched-Event wird mit seinen ursprünglichen Buchungswerten einschließlich der Klassifizierungseingaben und mit der zugehörigen Anreicherung gespeichert. | Datenmodell, Typen, Präzision und Migration. |
| PER-02 | Erneute Verarbeitung desselben Tupels aus Benutzer-ID, Konto-ID und Zeilenhash legt keinen zweiten Datensatz an und ändert den vorhandenen nicht. Derselbe Hash in einem anderen Benutzer- oder Kontokontext bildet einen eigenen Schlüssel. | DB-Constraint und Test paralleler Zustellungen. Hash-Semantik und MVP-Grenze stehen in [ADR 0006](../../decisions/0006-csv-row-hash.md). |
| PER-03 | Ein DB-Fehler führt nicht zur erfolgreichen Offset-Bestätigung eines ungespeicherten Datensatzes. Wiederholung nach Absturz ist sicher. | Commit-/Fehlerstrategie und Ausfalltests. |
| PER-04 | Benutzer, Konto, Buchungstag, Betragsvorzeichen, Quelle und Anreicherung bleiben nachvollziehbar. | Benutzer-/Konto-/Event-Vertrag und separate Verarbeitungszeit. |

Vorgeschlagene Umsetzung für PER-02 ist ein eindeutiger Schlüssel in
PostgreSQL und ein Insert, der bei einem identischen Duplikat keine Änderung
vornimmt. Die Datenbank muss auch bei konkurrierenden Inserts die Eindeutigkeit
absichern. Korrekturen mit geändertem Inhalt brauchen eine eigene fachliche Regel.

Q-09/Q-10 aus dem [Fragenregister](../../open-questions.md) sind vor einem
detaillierten Plan zu lösen. Das frühere SQL-Beispiel wird nicht als verbindliche
Migration übernommen: Identität, `DATE`/`TIMESTAMP`, Präzision, erneute
Anreicherung und Aufbewahrung müssen bewusst festgelegt werden.

Der vorhandene PostgreSQL-Container und die JPA-Abhängigkeit sind Voraussetzungen,
aber kein Nachweis existierender Tabellen oder einer Speicherpipeline.
