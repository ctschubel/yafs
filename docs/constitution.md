# YAFS Constitution

Status: Arbeitsgrundlage ab 17.11.2026. Diese Grundsätze übernehmen das bestehende
Zielbild und die in der SDD-Aufnahme bestätigten Regeln. Sie beschreiben
verbindliches Sollverhalten, keine bereits erfüllten Laufzeitgarantien.

## 1. Fachliche Daten müssen nachvollziehbar bleiben

- Geldbeträge werden dezimal und ohne binäre Gleitkommaarithmetik verarbeitet.
- Unlesbare oder ungültige Buchungsdaten dürfen nicht stillschweigend durch
  andere Werte ersetzt werden.
- Fehler, bewusst ignorierte Informationszeilen und erfolgreiche Verarbeitung
  müssen unterscheidbar sein.
- Jede zu importierende Buchung benötigt einen eindeutigen Kontobezug; die Bank
  allein identifiziert kein Konto.
- Die Zuordnung der Buchungen zum Benutzer bleibt vom Import bis zur Speicherung
  erhalten.
- Wiederholte Imports dürfen für denselben Buchungsschlüssel in PostgreSQL
  keinen zweiten Datensatz erzeugen. Für das MVP gelten die Grenzen des
  [Zeilenhashs](decisions/0006-csv-row-hash.md).

Details: [Domäne](domain.md), [Import-Spec](specs/001-csv-import/spec.md).

## 2. Komponenten besitzen klar begrenzte Verantwortungen

Ingestion normalisiert und veröffentlicht, Classification reichert an,
Persistence speichert dauerhaft. Die Zielarchitektur verwendet Events für die
Kommunikation dieser Stufen. PostgreSQL ist der geplante führende Datenspeicher;
Elasticsearch bleibt ein optionaler, abgeleiteter Index.

## 3. Schnittstellen sind explizit

Event-Strukturen werden zentral in Avro beschrieben. HTTP-Verträge und
Event-Semantik werden unter `contracts/` gepflegt. Struktur und fachliche
Bedeutung sind gemeinsam zu prüfen. Änderungen berücksichtigen alle betroffenen
Producer und Consumer sowie die Kompatibilität vorhandener Daten.

Events werden als unveränderliche Veröffentlichungen behandelt. Die genaue
Korrektur- und erneute Anreicherungsstrategie ist noch offen; daraus folgt
keine bereits implementierte Event-Sourcing-Architektur.

## 4. Erfolg muss der zugesagten Verarbeitungsstufe entsprechen

Für den CSV-Import bedeutet Erfolg bestätigte Kafka-Veröffentlichung. Daraus
folgt keine Zusage bereits erfolgter Klassifizierung oder Speicherung.
Die ganze Datei wird vor dem ersten Versand validiert. Dies stellt allein
keine atomare Veröffentlichung aller Events bei einem späteren Brokerfehler her.

## 5. Entwicklung folgt überprüfbarem Verhalten

Relevante Specs und Contracts werden vor der abhängigen Implementierung
geklärt. Akzeptanzkriterien bestimmen die Prüfungen. Bestandsverhalten wird bei
Widersprüchen nicht automatisch zum Soll erklärt. Dokumentation unterscheidet
zwischen implementiert, geplant, offen und tatsächlich geprüft.

Bestätigte Erkenntnisse werden in [Lessons Learned](lessons-learned.md) und,
wo sinnvoll, in Regressionstests überführt. Arbeitsablauf: [AGENTS.md](../AGENTS.md).

## 6. Technische Basis

Maven-Multimodul, Java, Quarkus für Ingestion, Spring Boot für die beiden
nachgelagerten Services sowie Kafka und Avro sind die vorhandene Ausgangsbasis.
Aktuelle Versionen stehen in den POMs und der [Architektur](architecture.md).
Diese Aufnahme friert keine Versionsnummern dauerhaft ein. Technologie- und
Versionswechsel müssen bewusst begründet und geprüft werden.

## Änderung dieser Grundsätze

Grundsatzänderungen ausdrücklich benennen, begründen und auf Auswirkungen auf
Domäne, Specs, Contracts und Tests prüfen. Bedeutende Architekturentscheidungen
werden als ADR dokumentiert. Beispiele und technische Detailpläne gehören in
die zuständigen Dokumente statt als zusätzliche Regeln in die Constitution.
