# Arbeitsweise in YAFS

## Zweck und Geltungsbereich

Diese Datei beschreibt den Entwicklungsablauf für das gesamte Repository. YAFS
wird schrittweise nach Spec-Driven Development (SDD) entwickelt: gewünschtes
Verhalten klären, betroffene Verträge festlegen, Umsetzung planen, implementieren
und gegen die Anforderungen prüfen. Dokumentation entsteht mit der Arbeit; vor
dem ersten Code muss nicht das gesamte System spezifiziert sein.

Ausdrückliche Anweisungen des Nutzers bestimmen den aktuellen Auftrag. Diese
Datei ist der Einstieg in den Projektkontext und ersetzt keine fachlichen
Spezifikationen. Regeln und Schnittstellenbeschreibungen werden an ihrem
zuständigen Ort gepflegt und von hier aus referenziert.

## Einstieg in einen Auftrag

1. Auftrag und vorhandene Änderungen mit `git status --short` prüfen. Fremde oder
   bereits vorhandene Änderungen erhalten; keine beiläufigen Bereinigungen.
2. `README.md`, `docs/architecture.md` und die betroffenen POMs bzw.
   Service-READMEs lesen, soweit sie für den Auftrag relevant sind.
3. Falls vorhanden, `docs/constitution.md` und die relevanten Teile von
   `docs/domain.md`, Komponentenbeschreibungen, Specs, Contracts, ADRs und
   Lessons Learned lesen. Den Kontext gezielt auswählen; nicht für jede
   Änderung sämtliche Dokumente laden.
4. Sollverhalten mit Code, Konfiguration und Tests vergleichen. Dokumentierte
   Ziele sind kein Nachweis bereits implementierter Funktionen. Widersprüche
   ausdrücklich benennen und vor der davon abhängigen Umsetzung auflösen.

Die folgenden Dokumentationspfade sind die vereinbarte Zielstruktur. Fehlende
Dateien sind kein automatischer Arbeitsstopp. Nur die für den aktuellen Auftrag
benötigten Inhalte anlegen; keine leeren Vorlagen oder vollständige Migration
der Dokumentation ohne Anlass erzeugen.

## Dokumentationsstruktur und Zuständigkeiten

| Ort | Inhalt und Zuschnitt |
| --- | --- |
| `README.md` | Projekteinstieg, aktueller Umfang, Start/Build, Links zur Dokumentation. |
| `docs/README.md` | Dokumentationslandkarte, sobald die Anzahl der Dokumente sie rechtfertigt. |
| `docs/constitution.md` | Projektweite, verbindliche Grundsätze und Qualitätsanforderungen. Technologien nur dann hier festlegen, wenn sie verbindliche Vorgaben sind. |
| `docs/architecture.md` | Systemaufbau, Datenfluss, Verantwortungsgrenzen, technischer Stack und Rahmenbedingungen. |
| `docs/domain.md` | Fachbegriffe, Beziehungen, Identitäten und fachliche Invarianten; mehr als ein Glossar. |
| `docs/components/<komponente>.md` | Verantwortung, ausgeschlossene Aufgaben, ein- und ausgehende Schnittstellen sowie Abhängigkeiten einer Komponente. |
| `docs/decisions/NNNN-<thema>.md` | Bedeutende Entscheidungen mit Kontext, Alternativen und Konsequenzen (ADRs). |
| `docs/specs/NNN-<feature>/spec.md` | Fachliches Ziel, Umfang, beobachtbares Verhalten, Fehlerfälle und Akzeptanzkriterien eines Features. |
| `docs/specs/NNN-<feature>/plan.md` | Technische Umsetzung, betroffene Komponenten und Contracts, Prüfstrategie und gegebenenfalls Migration. |
| `docs/specs/NNN-<feature>/tasks.md` | Konkrete Arbeitsschritte mit Abhängigkeiten, Prüfungen und Bearbeitungsstand. |
| `contracts/` | Zentrale Schnittstellenverträge und deren ergänzende Semantik. |
| `docs/lessons-learned.md` | Bestätigte Erfahrungen aus Fehlern mit konkreten Maßnahmen zur Vermeidung. |
| `AGENTS.md` | Arbeitsablauf, Kontextauswahl, Dokumentationspflege und Verifikation. |

Komponenten entlang ihrer Verantwortlichkeiten beschreiben. Ein Maven-Modul ist
nicht automatisch eine fachliche Komponente. Bestehende Beschreibungen erst
auslagern, wenn es der Verständlichkeit hilft; anschließend verlinken und
doppelte normative Beschreibungen entfernen.

## Zuschnitt von Features und Contracts

- Eine Spec beschreibt ein zusammenhängendes, unabhängig überprüfbares
  fachliches Verhalten. Beispiele: CSV-Import oder regelbasierte
  Klassifizierung. Weder pauschal einen ganzen Service noch jede private
  Methode als Feature behandeln.
- Ein Contract beschreibt eine Schnittstelle über eine Verantwortungsgrenze.
  Ein Service kann mehrere Contracts anbieten oder konsumieren; ein Feature
  kann mehrere Contracts verändern.
- Zusammengehörige HTTP-Endpunkte können in
  `contracts/http/ingestion.openapi.yaml` beschrieben werden.
- Die bestehenden Avro-Schemas bleiben unter `contracts/src/main/avro/`.
  Diesen Pfad nicht ohne entsprechende Build-Anpassung verschieben. Generierte
  Avro-Klassen nicht manuell bearbeiten.
- Event-Semantik bei Bedarf unter `contracts/events/<event>.md` ergänzen:
  Producer/Consumer, Feldbedeutung, Kafka-Key, Identität, Zustellungs- und
  Wiederholungsverhalten, Fehlerbehandlung und Kompatibilität. Feldlisten nicht
  aus dem Schema kopieren, sondern auf das Schema verweisen.
- Gemeinsam verwendete fachliche Regeln zentral in `docs/domain.md` pflegen.
  Feature-Specs verweisen auf diese Regeln und ergänzen ihr konkretes Verhalten.

## Ablauf einer fachlichen Änderung

### 1. Verhalten spezifizieren

Eine vorhandene passende Spec aktualisieren oder einen Feature-Ordner mit der
nächsten freien Nummer anlegen. In `spec.md` festhalten:

- Ziel und Nutzen sowie enthaltenen und ausgeschlossenen Umfang;
- relevante Eingaben, Ausgaben, Fehlerfälle und Randbedingungen;
- nummerierte Akzeptanzkriterien, beispielsweise `IMP-01`;
- konkrete Beispiele für Erfolg, Grenzfälle und Fehler;
- betroffene Contracts, Abhängigkeiten und offene Entscheidungen;
- Status, beispielsweise Entwurf, in Umsetzung oder implementiert.

Fachliche Entscheidungen nicht aus zufälligem Bestandsverhalten ableiten.
Wesentliche offene Fragen zu Datenverlust, Identität, Dubletten oder
Erfolgsgarantien vor der abhängigen Implementierung klären. Bereits entschiedene
Fragen nicht erneut zur Freigabe stellen. Routineentscheidungen innerhalb des
Auftrags selbst treffen und nachvollziehbar dokumentieren.

### 2. Grenzen und Contracts abgleichen

Spec auf Widersprüche zu Constitution, Domänenregeln, Architektur und
vorhandenen Contracts prüfen. Änderungen an Schnittstellen vor ihrer
Implementierung entwerfen und betroffene Producer/Consumer berücksichtigen.
Inkompatible Änderungen benötigen einen konkreten Versions- oder
Migrationsplan. Bedeutende neue Entscheidungen als ADR festhalten.

### 3. Plan und Aufgaben ableiten

`plan.md` beschreibt das Wie, `tasks.md` die ausführbaren Schritte. Aufgaben und
Prüfungen sollen auf Anforderungen bzw. Akzeptanzkriterien zurückführbar sein.
Abhängigkeiten und notwendige Integrationstests berücksichtigen. Keine
zusätzlichen Frameworks oder Infrastrukturkomponenten ohne fachlichen oder
technischen Bedarf einführen.

### 4. In kleinen Schritten implementieren und prüfen

Aufgaben der Reihe nach umsetzen und ihren Stand pflegen. Fachliches Verhalten
mit passenden Tests prüfen, einschließlich relevanter Fehler- und
Wiederholungsfälle. Tests sollen Anforderungen absichern und nicht lediglich
Implementierungsdetails nachbilden. Bei Abweichungen die Ursache klären; Specs
oder Tests nicht bloß an fehlerhaften Code angleichen.

### 5. Gegen die Spec abschließen

Akzeptanzkriterien, Contracts, Umsetzung und Prüfergebnisse abgleichen. Ein
Feature erst als implementiert markieren, wenn die Kriterien erfüllt und die
erforderlichen Prüfungen erfolgreich sind. Offene Arbeiten und nicht geprüfte
Annahmen sichtbar lassen. Abschließend knapp berichten: Änderung, Verifikation,
verbleibende Einschränkungen.

## Angemessener Umfang

- Für kleine Änderungen dürfen Spec, Plan und Aufgaben als Abschnitte in einer
  Datei stehen. Drei Dateien sind keine Voraussetzung für SDD.
- Für einen Fehler im bereits spezifizierten Verhalten die passende Spec
  heranziehen und einen sinnvollen Regressionstest ergänzen. Nur bei geändertem
  Sollverhalten die Spec ändern; kein Feature-Verzeichnis pro Bug erzwingen.
- Reine Textkorrekturen, Dokumentationspflege und verhaltensneutrale kleine
  Refactorings benötigen keinen eigenen vollständigen SDD-Zyklus.
- Beim Einstieg in vorhandenen Code die betroffene Funktion schrittweise
  spezifizieren und Abweichungen erfassen. Keine vollständige nachträgliche
  Spezifikation des gesamten Repositories voraussetzen.

## Wann welche Dokumente aktualisiert werden

- **Fachliches Verhalten:** Spec vor der abhängigen Umsetzung aktualisieren;
  Plan, Aufgaben und Tests anschließend daran ausrichten.
- **Gemeinsame Begriffe oder Invarianten:** `docs/domain.md` und betroffene
  Specs/Contracts auf Konsistenz prüfen.
- **Schnittstellen:** Zentrale Contracts, Producer/Consumer und relevante
  Contract- bzw. Integrationstests gemeinsam anpassen.
- **Verantwortung, Datenfluss oder Infrastruktur:** Architektur und betroffene
  Komponentenbeschreibungen aktualisieren.
- **Wichtige Entscheidung:** ADR anlegen. Abgelöste ADRs erhalten und als
  abgelöst mit Verweis auf die Nachfolgeentscheidung kennzeichnen.
- **Projektweite Grundsätze:** Constitution bewusst ändern und Auswirkungen auf
  bestehende Specs, Contracts und Prüfungen erfassen.
- **Start, Build oder tatsächlicher Funktionsumfang:** README und betroffene
  Service-Dokumentation aktualisieren. Geplante Funktionen als geplant markieren.
- **Arbeitsablauf:** Diese Datei aktualisieren.

Feature-Specs bleiben auch nach der Implementierung die Beschreibung des
gültigen Verhaltens. Spätere Änderungen desselben Verhaltens dort nachziehen;
eigenständige neue Fähigkeiten erhalten eigene Specs und verweisen auf
bestehende Regeln. Frühere Fassungen bewahrt Git. Pläne und erledigte Aufgaben
dokumentieren die Umsetzung; bei wesentlichen neuen Arbeitspaketen einen klar
gekennzeichneten neuen Abschnitt ergänzen. Dieselbe Regel nicht in mehreren
Specs unabhängig pflegen.

## Lessons Learned

Vor Änderungen die für den betroffenen Bereich relevanten Einträge prüfen.
Nach bestätigten, überraschenden, wiederkehrenden oder folgenreichen Fehlern
eine kurze Erkenntnis ergänzen, sofern sie zukünftiger Arbeit hilft:

- **Kontext und Beobachtung:** Was ist unter welchen Bedingungen passiert?
- **Ursache:** Was ist nachgewiesen? Verbleibende Vermutungen kennzeichnen.
- **Konsequenz:** Welche konkrete Regel oder Änderung verhindert die Wiederholung?
- **Nachweis:** Link auf Test, Codeänderung, Issue oder nachvollziehbare Reproduktion.

Keine Vorfälle, Ursachen oder erfolgreichen Prüfungen erfinden. Eine mögliche
Schwachstelle zunächst als Befund bzw. offene Frage behandeln. Erkenntnisse
bei Bedarf in Spec, Contract, Constitution oder automatisierte Prüfungen
überführen und dorthin verlinken. Lessons Learned ersetzen diese Dokumente
nicht. Überholte Einträge entfernen oder mit Begründung als abgelöst markieren;
keine widersprüchliche Sammlung allgemeiner Warnungen aufbauen.

## Verifikation im Repository

Versionen und Build-Einstellungen aus den POMs ableiten. Ingestion benötigt
Java 21. Contracts und Spring-Boot-Module kompilieren für Java 17.
Keine stillschweigenden Versions-Upgrades durchführen.
Aus dem Projektstamm sind beispielsweise folgende Prüfungen möglich:

```bash
# Betroffenen Service einschließlich benötigter Reactor-Module testen
mvn -pl services/ingest-service -am test

# Reactor einschließlich Contracts und aller Services testen
mvn test

# Paketierung und Framework-Build prüfen, wenn Verdrahtung/Startfähigkeit betroffen ist
mvn -pl services/ingest-service -am package

# Whitespace-Fehler in Änderungen prüfen
git diff --check
```

Den Modulpfad an die Änderung anpassen. Mit den betroffenen Prüfungen beginnen;
bei gemeinsamen Contracts die abhängigen Module berücksichtigen. Unit-Tests
belegen keine funktionierende CDI-Verdrahtung oder Kafka-/Datenbankintegration.
Für entsprechende Änderungen passende Build- und Integrationstests verwenden.
Tests mit synthetischen bzw. anonymisierten Daten ausführen; keine privaten
Bankexporte oder Zugangsdaten in Repository, Logs oder Dokumentation aufnehmen.

Eine reine Änderung dieser Arbeitsanweisung benötigt keinen Maven-Testlauf.
Fehlende Abhängigkeiten, Infrastruktur oder Umgebungsfehler als Einschränkung
berichten und von Fehlern der Implementierung unterscheiden. Nur tatsächlich
ausgeführte und erfolgreiche Prüfungen als bestanden ausweisen.
