# 004: Gespeicherte Buchungen neu klassifizieren

Status – Entwurf für ein Folgefeature. Baut auf der
[Klassifizierung nach Spec 002](../002-rule-based-classification/spec.md) und
der [Buchungsspeicherung nach Spec 003](../003-transaction-persistence/spec.md) auf.

## Ziel und Umfang

Ein Betreiber kann geänderte Klassifizierungsregeln gezielt auf bereits
gespeicherte Buchungen anwenden. Ein Lauf wählt eine abgegrenzte Menge von
Buchungen und verwendet für die gesamte Verarbeitung denselben
Konfigurationsstand. Ein Lauf wiederholt die fachliche Klassifizierung nach
Spec 002 auf Basis der gespeicherten ursprünglichen Buchungsfelder.

Der Lauf darf die daraus abgeleiteten Felder für Kategorie, normalisierte
Gegenpartei, Regel-ID und Konfigurationsversion aktualisieren. Benutzer,
Konto, Buchungs-ID und ursprüngliche Buchungsfelder bleiben erhalten.
Ein gewöhnlicher Wiederimport folgt weiterhin der Dublettenregel aus
[ADR 0005](../../decisions/0005-deduplication-in-persistence.md).

## Abhängigkeiten

- Persistence hält die ursprünglichen, für die Klassifizierung verwendeten
  Buchungsfelder aus dem [Buchungsmodell](../../../contracts/events/transaction-mvp.md)
  neben der aktuellen Anreicherung vor. Der Lauf kann damit auf dem
  gespeicherten Bestand arbeiten, auch wenn die Kafka-Aufbewahrungsfrist
  abgelaufen ist.
- Classification muss den für einen begonnenen Lauf festgelegten Regelstand
  auch nach einem Neustart wieder bereitstellen können. Dafür wird das
  Konfigurationsdokument benötigt. Die Versions-ID allein enthält die
  Regeln nicht. Das [Speicherkonzept in Plan 002](../002-rule-based-classification/plan.md#dauerhafte-regelstände)
  skizziert eine Ablage nach Version.

## Vorgeschlagene Akzeptanzkriterien

| ID | Beobachtbares Verhalten |
| --- | --- |
| RECLS-01 | Ein explizit gestarteter Lauf erfasst eine abgegrenzte Buchungsmenge und verwendet bis zum Abschluss die gewählte Konfigurationsversion, auch bei einem Wechsel des aktiven Regelsatzes. |
| RECLS-02 | Nur Anreicherungsfelder ausgewählter Buchungen können sich ändern. Anzahl der Buchungen, ihre Schlüssel und ihre ursprünglichen Felder bleiben erhalten. |
| RECLS-03 | Der gespeicherte Klassifizierungsstand ist über Konfigurationsversion und, bei einem Treffer, Regel-ID nachvollziehbar. Der Lauf weist aktualisierte, unveränderte und fehlgeschlagene Buchungen aus. |
| RECLS-04 | Die Wiederaufnahme desselben Laufs nach einer Unterbrechung erzeugt keine zusätzlichen Buchungen oder doppelten Änderungen. Ist der festgelegte Regelstand nicht verfügbar, wird ein Fehler ausgewiesen und keine Ersatzversion angewendet. |

## Beispiel

Ein Lauf bearbeitet die Oktoberbuchungen eines Kontos mit Regelstand B. Eine
zuvor als `uncategorized` gespeicherte Ausgabe erhält die Kategorie
`transport`, weil B den Bahnanbieter erkennt. Der Name aus dem Bankexport,
das Buchungsdatum und der Betrag bleiben erhalten. Buchungen anderer Konten
und Monate bleiben unverändert. Ein während des Laufs aktivierter
Regelstand C ändert den laufenden Auftrag nicht.

## Vor der Umsetzung zu entscheiden

- Wer darf einen Lauf starten und welche Auswahlfilter gehören ins erste
  Inkrement? Vorgeschlagen sind Benutzer, Konto und Buchungszeitraum.
- Wann steht die Zielmenge fest und wie werden neu eintreffende Buchungen
  während des Laufs behandelt?
- Wie werden Fortschritt, Wiederaufnahme nach einem Deployment und
  überlappende Läufe behandelt? Ein verspäteter Lauf darf die Ergebnisse
  eines später beauftragten Laufs für dieselbe Buchung nicht unbemerkt
  überschreiben.
- Welche Historie braucht der Betreiber neben dem aktuellen Ergebnis und
  dem Laufbericht? Aufbewahrung alter Anreicherungen und eine Vorschau vor
  der Übernahme sind offene Produktentscheidungen.

Aus diesen Entscheidungen folgen der Auftrags- und Ergebnisvertrag sowie der
technische Plan für Lesen, Klassifizieren und Speichern. Der Vertrag für
reguläre `EnrichedTransaction`-Lieferungen bleibt Grundlage für Spec 003.
