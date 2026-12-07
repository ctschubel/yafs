# 005 · Umsätze ansehen und auswerten

**Status – implementiert.** Die deutschsprachige Weboberfläche läuft lokal. Jeder Aufrufer kann die gespeicherten Umsätze aller Benutzer und Konten prüfen und gemeinsam auswerten. Die Oberfläche verwendet Vue 3, TypeScript und Vite. Ihre Umsetzungsschritte und Prüfungen stehen im [Plan](plan.md).

## Grundlage

Der CSV-Import für DKB und Volksbank veröffentlicht Buchungen. Classification ergänzt Kategorie und normalisierte Gegenpartei. Persistence speichert die Buchungen in PostgreSQL und bietet bereits eine paginierte Liste sowie einen Einzelabruf für jeweils einen Benutzer. Für die gemeinsame Liste und Auswertung erweitert Spec 005 den Lesepfad. Ein erfolgreicher Import bestätigt die Veröffentlichung in Kafka. Auf der Oberfläche erscheint eine Buchung, sobald Persistence sie gespeichert hat und die Ansicht neu geladen wird. [Architektur](../../architecture.md) · [Lesevertrag](../../../contracts/http/persistence.openapi.yaml)

## Umsätze, Auswertung und Monatsansicht

**Umsätze** ist die Startansicht. Sie zeigt anfangs die neuesten Buchungen zuerst. Der Schalter „Ausgaben · Beides · Einnahmen“ filtert anhand des Vorzeichens. „Beides“ ist voreingestellt und enthält auch Nullbeträge. Die Spaltenüberschriften sortieren nach Tag, Gegenpartei, Zweck, gespeicherter Kategorie-ID, Benutzer, Konto oder Betrag. Ein weiterer Klick kehrt die Richtung um. Richtungsfilter und Sortierung gelten für die gesamte Umsatzliste und bleiben beim Zurückkehren in den Reiter erhalten. Buchungstag, Gegenpartei, Verwendungszweck, Kategorie und Betrag lassen sich zeilenweise lesen. Benutzerkennung und Konto machen die Herkunft jeder Zeile erkennbar. Ein Klick oder die Tastatur öffnet die Details mit eigener IBAN, ursprünglichem Namen, vollständigem Verwendungszweck, gespeicherter normalisierter Gegenpartei und Kategorie.

**Auswertung** berücksichtigt beide Buchungsrichtungen für die gemeinsamen Konto-, Zeitraum- und Suchfilter. Sie beantwortet drei Fragen. Wie hoch sind die Eingänge? Wie hoch sind die Ausgänge? Welche Kategorien, Gegenparteien oder Verwendungszwecke erklären diese Beträge? Oben stehen Eingänge, Ausgänge und Netto im gewählten Zeitraum. Darunter wechselt man die Gruppierung. Jede Zeile zeigt die Anzahl der Buchungen und die drei Geldwerte. Ein horizontaler Balken ergänzt den Vergleich der Ausgänge. Netto ist die Summe der Buchungen im Zeitraum. Ein Anfangs- oder Kontostand wird dafür nicht benötigt.

Beide Ansichten teilen die Filter eigene IBAN und Buchungstag von/bis einschließlich. Zum Einstieg gelten alle Benutzer, alle Konten und der gesamte Zeitraum. Ein IBAN-Filter erfasst Buchungen mit dieser IBAN bei allen Benutzern. Jede gespeicherte Buchung zählt einmal, auch wenn dieselbe Exportzeile für zwei Benutzer importiert wurde. Für das erste Inkrement genügt ein optionales IBAN-Eingabefeld. So lässt sich auch ein Konto auswählen, das auf der gerade geladenen Seite fehlt.

| Gruppierung | Welche Buchungen gehören zusammen? |
| --- | --- |
| Kategorie | Gleiche gespeicherte Kategorie-ID. `uncategorized` erscheint als „Ohne Kategorie“. Bei verfügbarem Katalog erscheint der Kategoriename. Fehlt der Eintrag oder ist Classification unerreichbar, erscheint die gespeicherte ID. |
| Gegenpartei | Gleicher gespeicherter Wert von `merchantNormalized`. Damit wirken sich die bei der Klassifizierung angewendeten Aliase aus. Ein leerer Wert erscheint als „Ohne Gegenpartei“. |
| Verwendungszweck | Gleicher gespeicherter Text nach Entfernen äußerer Leerzeichen. Groß-/Kleinschreibung, innere Leerzeichen und Referenznummern bleiben bedeutsam. Fehlende und leere Werte bilden die Gruppe „Ohne Verwendungszweck“. |

Ein fehlender Wert erhält einen eigenen Gruppenschlüssel. Eine Buchung mit dem tatsächlichen Text „Ohne Verwendungszweck“ bleibt dadurch von fehlenden Angaben unterscheidbar. Fuzzy-Gruppierung ist eine spätere Option. Für sie wäre zuerst anhand synthetischer Beispiele festzulegen, wann etwa zwei ähnliche Empfänger tatsächlich zusammengehören und wie man eine falsche Zuordnung erkennt.

## Monatsansicht

Im Reiter **Monate** wählt man einen Kalendermonat samt Jahr. Das Tortendiagramm zeigt, welchen Anteil jede gespeicherte Kategorie an den Ausgaben dieses Monats hat. Maßgeblich ist der Buchungstag. Ausgaben sind die Beträge aller negativen Buchungen als positive Größen. Gutschriften und Nullbeträge tragen nichts zur Ausgabensumme bei. Konto, Suche und „Nur ohne Kategorie“ wirken wie in der Umsatzliste. Die Monatswahl gilt anstelle der dortigen Datumsgrenzen.

Anfangs sind alle Kategorien mit Ausgaben sichtbar, einschließlich „Ohne Kategorie“. Neben jeder Kategorie stehen ein Kontrollkästchen, Betrag und Anteil. Beim Überfahren eines Kreissegments mit der Maus erscheinen Kategoriename, Ausgabenbetrag und Anteil direkt am Diagramm. Abgewählte Kategorien können jederzeit wieder eingeblendet werden. Beim Monatswechsel bleibt die Auswahl erhalten. Der Monatsgesamtbetrag umfasst weiterhin alle Ausgaben der gefilterten Buchungen. Der Betrag „Im Diagramm“ und die Prozentwerte beziehen sich auf die sichtbaren Kategorien.

## Händler und übersehene Klassifizierungen suchen

Umsätze und Auswertung teilen ein Suchfeld für ursprüngliche Gegenpartei, normalisierte Gegenpartei und Verwendungszweck. Die Suche gilt zunächst für alle Kategorien. Mit „Nur ohne Kategorie“ lässt sich die Auswahl auf `uncategorized` eingrenzen, auch bei leerem Suchfeld.

Das erste Inkrement unterstützt eine fehlertolerante Textsuche. Jedes durch Leerraum getrennte Suchwort muss in mindestens einem der drei Felder vorkommen. Teiltexte zählen unabhängig von Groß- und Kleinschreibung. Mit „Tippfehler zulassen“ (Voreinstellung) darf ein Suchwort aus mindestens vier Buchstaben oder Ziffern außerdem um ein Zeichen von einem vollständigen Wort abweichen. Einfügen, Entfernen, Ersetzen oder Vertauschen zweier benachbarter Zeichen zählt als ein Fehler. Sonderzeichen im Suchtext gelten wörtlich. Ein Regex-Modus ist eine mögliche Erweiterung. Die Klassifizierung einer gefundenen Buchung richtet sich weiterhin nach ihrem gespeicherten Stand.

## Gestaltung und Anschauungsbeispiel

Das [interaktive HTML-Anschauungsbeispiel](anschauungsbeispiel.html) lässt sich direkt im Browser öffnen. Mit synthetischen Buchungen lassen sich die Umsatzsuche, die gruppierte Auswertung und das Ein- und Ausblenden von Kategorien im Monatsdiagramm ausprobieren.

Ein heller Arbeitsbereich in warmem Weiß (`#F8F7F4`), dunkelgraue Schrift (`#212C32`) und Petrol (`#006B68`) für aktive Navigation, Fokus und Auswertungsbalken. Eingänge und Ausgänge sind an Vorzeichen und Beschriftung zu erkennen. Beträge stehen rechtsbündig mit gleich breiten Ziffern. Lange Verwendungszwecke werden in der Liste gekürzt und im Detail vollständig angezeigt. Auf kleinen Bildschirmen zeigt jede Buchung zuerst Tag, Gegenpartei und Betrag, darunter die Kategorie.

So könnte die Auswertung zweier synthetischer Buchungen aussehen. Die Auswahl der Gruppierung steht direkt über den Werten, die sie verändert.

```text
YAFS     Umsätze     [Auswertung]     Monate     Verwaltung

Konto: Alle Konten                 Zeitraum: Mai 2026

Eingänge          Ausgänge          Netto im Zeitraum
+100,00 €         −27,00 €          +73,00 €

Gruppieren nach: [Kategorie ▾]

Kategorie       Buchungen     Eingänge    Ausgänge       Netto
groceries               1       0,00 €    −27,00 €    −27,00 €
income                  1    +100,00 €      0,00 €   +100,00 €
```

## Akzeptanzkriterien für das erste Inkrement

| ID | Beobachtbares Verhalten |
| --- | --- |
| GUI-01 | Jeder Aufrufer kann ohne Anmeldung, Rollenprüfung oder konfigurierte Benutzerkennung die Umsätze aller Benutzer und Konten auflisten, auswerten und einzeln öffnen. |
| GUI-02 | Die Liste ist über den gesamten Bestand paginiert und bei gleichem Sortierwert anhand des vollständigen Schlüssels stabil sortiert. Ein Sortier- oder Filterwechsel beginnt auf der ersten Seite. Beim Wechsel zur Auswertung bleiben Konto und Zeitraum erhalten. Der Einzelabruf verwendet Benutzer-ID, eigene IBAN und Zeilenhash gemeinsam. |
| GUI-03 | Jede passende gespeicherte Buchung gehört je Gruppierung genau einer Gruppe an. Eingänge summieren positive, Ausgänge negative Beträge mit Vorzeichen. Netto ist deren Summe. Nullbeträge zählen als Buchung. Gesamtwerte umfassen sämtliche Treffer, auch wenn nur eine Seite der Liste oder der Gruppen sichtbar ist. Geldwerte bleiben bis zur Anzeige dezimal exakt und zeigen mindestens zwei Nachkommastellen sowie bei Bedarf weitere signifikante Stellen. |
| GUI-04 | Ein leerer Trefferbestand zeigt einen Leerzustand, die Auswertung zusätzlich Nullsummen. Eine ungültige Filtereingabe zeigt den Grund. Bei einem Dienstfehler bietet die UI erneutes Laden mit denselben Filtern an. Eine verspätete Antwort auf frühere Filter kann die aktuelle Ansicht nicht überschreiben. |
| GUI-05 | Navigation, Filter, Seitenwechsel, Gruppenauswahl und Buchungsdetails sind mit der Tastatur erreichbar. Der Fokus ist sichtbar. Auf schmalen Bildschirmen bleiben Beträge und vollständige Buchungsdetails zugänglich. |
| GUI-06 | Umsätze und Auswertung funktionieren auch bei gestopptem Classification-Service für bereits gespeicherte Buchungen. Der sichtbare Reiter „Verwaltung“ öffnet eine eigene Seite mit dem Hinweis „Hier können künftig Klassifizierungsregeln bearbeitet werden.“ Der Platzhalter funktioniert auch bei gestopptem Classification-Service. |
| GUI-07 | Suchtext, Tippfehlertoleranz und „Nur ohne Kategorie“ gelten gemeinsam mit Konto und Zeitraum. Liste, Gruppenzähler und Summen berücksichtigen dieselben Treffer über alle Seiten. Beim Wechsel der Ansicht bleibt die Suche erhalten. |
| GUI-08 | Der gewählte Kalendermonat zeigt Ausgaben nach Kategorien mit Betrag und Anteil. Ausblenden aktualisiert Diagramm, sichtbare Summe und Anteile. Bei einem Monat ohne Ausgaben oder vollständig abgewählter Auswahl erscheint der passende Leerzustand. Die Kategorieauswahl wirkt nur im Monatsreiter. |

## Beispiele für die Abnahme

- **Monat auswerten.** Im Mai ergeben Ausgaben von 60 EUR für Wohnen, 30 EUR für Lebensmittel und 10 EUR für Mobilität Anteile von 60 %, 30 % und 10 %. Eine Gutschrift von 15 EUR für Lebensmittel beeinflusst diese Werte nicht. Wird Wohnen ausgeblendet, bleibt die Monatssumme 100 EUR. Im Diagramm sind 40 EUR sichtbar, davon 75 % Lebensmittel und 25 % Mobilität.

- **Übersehenen Händler finden.** Die Suche nach „Wochenmarkt“ findet auch „Wochnmarkt West“ (−19,40 EUR, ohne Kategorie). Ohne Tippfehlertoleranz entfällt dieser Treffer. Mit Toleranz und „Nur ohne Kategorie“ bleibt bei zwei korrekt klassifizierten Wochenmarkt-Umsätzen genau dieser dritte Treffer übrig.

- **Über Seitengrenzen.** Anna hat im Mai auf Konto A einen Eingang von 100,00 EUR und einen Ausgang von 27,00 EUR. Ben hat denselben Ausgang mit gleicher IBAN und gleichem Zeilenhash sowie einen Eingang von 10,00 EUR auf Konto B. Bei Seitengröße eins sind alle vier Buchungen erreichbar. Die Auswertung zeigt vier Buchungen und +56,00 EUR netto. Der Filter auf die IBAN von A ergibt drei Buchungen und +46,00 EUR. Beim Öffnen der gleichlautenden Ausgänge zeigt das Detail einmal Anna und einmal Ben.
- **Gruppierung wechseln.** Zwei synthetische Ausgänge von −10,10 und −0,20 EUR mit derselben gespeicherten Gegenpartei und den Zwecken „Rechnung 41“ und „Rechnung 42“ ergeben eine Gegenparteigruppe zu −10,30 EUR, aber zwei Zweckgruppen. Eine weitere Buchung ohne Zweck über 0,00 EUR bildet eine dritte Zweckgruppe mit Anzahl eins.
- **Zeitraum korrigieren.** Liegt „von“ nach „bis“, erscheint ein Hinweis am Datumsfilter. Nach der Korrektur lässt sich dieselbe Ansicht neu laden. Fallen beide Grenzen auf denselben Buchungstag, zählen alle passenden Buchungen an diesem Tag.

## Verwaltungsreiter und späterer Regeleditor

Der Platzhalter gehört zum ersten Inkrement. Später wird an derselben Stelle der Regeleditor eingebunden. Er liest den aktiven Regelstand über die Admin-API von Classification und sendet Änderungen an deren Regel-Endpunkte. Classification verwaltet und validiert Kategorien, Regeln und Gegenpartei-Aliase. Der Editor nutzt das gelieferte `ETag` als `If-Match` beim Schreiben. Die Speicherung des Regelstands liegt bei Classification, derzeit im Arbeitsspeicher. Die Anwendung geänderter Regeln auf historische Umsätze ist separat geplant. CSV-Upload, Regelbearbeitung, Neuklassifizierung, Benutzerverwaltung und Authentifizierung liegen außerhalb dieses GUI-Inkrements. [Admin-Vertrag](../../../contracts/http/classification-admin.openapi.yaml) · [Spec 004](../004-transaction-reclassification/spec.md)
