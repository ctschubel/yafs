# Umsetzungsplan für die Umsatzoberfläche

**Status – abgeschlossen.** Die Abnahme deckt GUI-01 bis GUI-08 aus [Spec 005](spec.md) ab.

## Datenweg

Der Browser lädt statische Dateien und ruft die API unter demselben lokalen Ursprung auf. Ein Webserver leitet die lesenden Buchungsanfragen an Persistence weiter. Im Entwicklungsbetrieb übernimmt der Vite-Proxy diese Weiterleitung. PostgreSQL-Zugang, Migrationen und SQL bleiben vollständig bei Persistence. Dessen Repository kann Filterung und Gruppierung in einer Datenbankabfrage ausführen. Umsatzliste und Gruppentabelle laden nur die angeforderte Ergebnisseite. Für das Monatsdiagramm liest die UI alle Seiten der Kategorieauswertung. Kafka und der optionale Elasticsearch-Index liegen außerhalb des Lesepfads.

Die UI wird lokal am Loopback-Interface veröffentlicht. Für Liste und Auswertung leitet der Proxy Anfragen ohne Benutzerkennung des Aufrufers weiter. Beim Einzelabruf übernimmt die UI den vollständigen Buchungsschlüssel aus der gewählten Zeile.

## Technologiewahl für YAFS

Die erste Version verwendet Vue 3, TypeScript und Vite. Liste und Auswertung teilen sich die Filterkomponente. Die TypeScript-Typen bilden den HTTP-Vertrag einschließlich der Dezimalstrings für Geldbeträge ab. Vite baut die statischen Dateien für die lokale Auslieferung. Die Gründe für die Wahl und die betrachtete Alternative Next.js stehen in [ADR 0009](../../decisions/0009-umsatzoberflaeche-vue.md).

## Lesevertrag

Die benutzerspezifische Buchungsliste verlangt weiterhin einen konkreten Benutzer in `X-User-Id`. Für die GUI definiert der [Persistence-Contract](../../../contracts/http/persistence.openapi.yaml) zwei zusätzliche GET-Operationen. So kann Persistence über den gesamten Bestand filtern, zählen und paginieren. Der Browser muss dafür keine Benutzer ermitteln.

- **Gemeinsame Liste** über `GET /api/v1/reporting/transactions`. Antwort und Seitenparameter folgen der bestehenden Buchungsliste einschließlich `userId` und `accountIban` je Zeile. Standard ist der Buchungstag absteigend. Die Listenparameter `flow`, `sortBy` und `order` steuern Betragsauswahl und Spaltensortierung vor der Paginierung. Benutzer-ID, eigene IBAN und Zeilenhash lösen Gleichstände auf.
- **Gemeinsame Auswertung** über `GET /api/v1/reporting/transaction-aggregates`. Die Auswertung berücksichtigt dieselben Konto-, Datums- und Suchfilter wie die Liste in der Einstellung „Beides“.
- **Detail** über das vorhandene `GET /api/v1/transactions/{transactionId}` mit `accountIban` und der `userId` der ausgewählten Buchung als `X-User-Id`. Diese ID bezeichnet den Eigentümer der Buchung. Jeder Aufrufer kann jedes angezeigte Detail öffnen. Bei einer Kennung, die sich im Browser nicht verlustfrei als HTTP-Header übertragen lässt, verwendet die Detailansicht die vollständigen Buchungsdaten der gewählten Listenzeile. Beide GET-Operationen liefern dieselbe Buchungsrepräsentation.

| Teil | Verhalten |
| --- | --- |
| Auswahl | Alle Benutzer sind eingeschlossen. Optional schränken `accountIban`, `from` und `to` Liste und Auswertung ein. Pflichtparameter `groupBy` erlaubt `category`, `counterparty` oder `purpose`. |
| Suche (GUI-07) | Beide Reporting-Operationen verwenden dieselben optionalen Parameter `q`, `allowTypos` (Standard `true`) und `uncategorizedOnly` (Standard `false`). Persistence wendet die Suchbedingungen vor Gruppierung, Zählung und Paginierung an. Ein leerer Suchtext lässt alle übrigen Filter wirken. |
| Umfang | `page` und `size` paginieren Gruppen mit denselben Grenzen wie bei der Liste. `totalGroups` zählt alle Gruppen. `totals` enthält `count`, `income`, `expenses`, `net` für alle gefilterten Buchungen. |
| Gruppen | `items` enthält pro Gruppe den Schlüssel `key` und dieselben vier Kennzahlen. `null` repräsentiert die Gruppe fehlender Angaben. Sortierung nach Ausgabenbetrag aufsteigend (größter Abfluss zuerst), bei Gleichstand nach Schlüssel in stabiler binärer Reihenfolge, fehlender Schlüssel zuletzt bei Gleichstand. |
| Präzision und Konsistenz | PostgreSQL summiert dezimal. Überschreitet eine Summe den PostgreSQL-Zahlenbereich, berechnet Persistence aus den gefilterten Einzelbeträgen die Gruppen und Gesamtsummen mit `BigDecimal`. Die API liefert Geldwerte als Dezimalstrings in EUR. Gruppenseite, Gruppenzahl und Gesamtsummen einer Antwort beziehen sich auf denselben Datenbankstand. |
| Leere und fehlerhafte Abfragen | Keine Treffer ergeben HTTP 200 mit leerer Seite, null Gruppen und Nullsummen. Eine Seite jenseits der letzten Gruppe ist leer und behält die Gesamtwerte. Ungültige Gruppierung, Filter und Paginierung ergeben wie bei der Liste HTTP 400 mit Problem Details. |

## Aufgaben

- [x] Reporting-Vertrag, Antwortbeispiele und Validierungsfehler beschreiben.
- [x] Liste, Gruppierung und exakte Summen im Persistence-Service implementieren.
- [x] Umsatzliste, Detailansicht und lokale Auslieferung über Compose anbinden.
- [x] Gruppierte Auswertung, Verwaltungsplatzhalter und gemeinsame Navigation umsetzen.
- [x] Fehlertolerante Suche und Filter für übersehene Klassifizierungen ergänzen.
- [x] Monatsdiagramm mit vollständiger Kategorieauswahl und sichtbaren Anteilen umsetzen.

## Prüfnachweise

| Kriterien | Umsetzung und Prüfung |
| --- | --- |
| GUI-01, GUI-02 | Acht synthetische CSV-Buchungen über Ingestion, Kafka und Classification importiert und im Browser ohne Anmeldung geöffnet. Zwei Benutzer mit identischer IBAN und identischem Zeilenhash blieben im Einzelabruf unterscheidbar. Mit 103 weiteren Buchungen Paginierung über drei Seiten und Rücksprung zur ersten Seite beim Filtern geprüft. |
| GUI-03 | Gegenpartei-, Zweck- und Kategorieauswertung gegen gespeicherte Buchungen geprüft. PostgreSQL-Integrationstests decken Nullbeträge, fehlende Gruppenschlüssel, Summen auf leeren Folgeseiten und einen Überlauf des PostgreSQL-Zahlenbereichs ab. Contract-Tests vergleichen die generierten OpenAPI-Dokumente mit dem zentralen Vertrag. |
| GUI-04 | In Chrome ungültigen Zeitraum korrigiert, eine fehlgeschlagene Anfrage erneut geladen und bei einem schnellen Filterwechsel die ältere Antwort verzögert. Die Ansicht zeigte die Ergebnisse der letzten Auswahl. |
| GUI-05 | Navigation und Buchungsdetails mit der Tastatur bedient. Umsatzliste und Monatsansicht bei 360 CSS-Pixeln geprüft. Ein zusätzlicher Browsertest mit synthetischer API prüfte bei 320 CSS-Pixeln die Detailanzeige für lange Beträge und Verwendungszwecke. |
| GUI-06 | Im separaten Compose-Projekt Classification gestoppt. Ein frischer Browser konnte die Verwaltung ohne API-Aufruf öffnen und gespeicherte Umsätze und Gruppen mit ihren Kategorie-IDs anzeigen. |
| GUI-07 | Im Browser lieferte die Suche nach „Wochenmarkt“ mit Tippfehlertoleranz drei Buchungen. Die Einschränkung auf „Nur ohne Kategorie“ ließ genau den übersehenen Händler übrig. Dieselben Filter wirkten beim Wechsel zur Auswertung. |
| GUI-08 | Monate mit Gutschriften, ohne Ausgaben und mit vollständig abgewählter Auswahl geprüft. Im Februar 2024 wurden alle 103 Ausgabenkategorien aus zwei API-Seiten berücksichtigt. Nach Ausblenden der größten Kategorie blieben bei einer Monatssumme von 9.007.199.254.740.993,0313 EUR exakt 0,0306 EUR im Diagramm. |

Am 7. Dezember 2026 bestanden alle 213 Maven-Tests (30 Ingestion, 130 Classification, 53 Persistence) und alle acht Frontend-Tests. Der TypeScript- und Vite-Produktionsbuild sowie der Compose-Build für Persistence und die Oberfläche waren erfolgreich. Zwei einzeln speicherbare Beträge mit je 131.072 Vorkommastellen ergaben auch über den gebauten HTTP-Stack die exakte Gruppen- und Gesamtsumme.

Der Dreiwegeschalter und die Sortierung der Umsatzliste wurden mit 111 synthetischen Buchungen in Chrome geprüft. Ein Sortierwechsel auf Seite zwei begann wieder auf Seite eins. Alle sieben Sortierfelder waren bei 320 CSS-Pixeln mit der Tastatur erreichbar. Die PostgreSQL-Tests prüfen die beiden Vorzeichen, numerische Betragsreihenfolge, Nullbeträge, fehlende Texte und die Trefferzahl über mehrere Seiten.

Die Hover-Anzeige wurde im Produktionsbuild mit synthetischen Monatsdaten in Chrome geprüft. Beim Überfahren der drei Segmente erschienen jeweils Kategoriename, Betrag und Anteil. Nach Ausblenden von Wohnen stieg der sichtbare Anteil für Lebensmittel von 30 % auf 75 %. Auch ein einzelnes Segment mit 100 %, das Verlassen des Kreises und die vollständig ausgeblendete Auswahl wurden geprüft.

Die automatisierten Prüfungen lassen sich mit `mvn test` im Projektstamm sowie `npm ci`, `npm test` und `npm run build` im Verzeichnis `frontend/` wiederholen. Die Maven-Integrationstests benötigen Docker. Der Browserdurchlauf verwendete die gebaute Oberfläche und synthetische Daten in einem separaten Compose-Projekt. Die [Startanleitung](../../../README.md) beschreibt den lokalen Betrieb.
