# Umsetzungsplan für die Umsatzoberfläche

**Status – Vorschlag zu [Spec 005](spec.md).** Die folgenden Aufgaben sind offen.

## Datenweg

Der Browser lädt statische Dateien und ruft die API unter demselben lokalen Ursprung auf. Ein Webserver leitet die lesenden Buchungsanfragen an Persistence weiter. Im Entwicklungsbetrieb übernimmt der Vite-Proxy diese Weiterleitung. PostgreSQL-Zugang, Migrationen und SQL bleiben vollständig bei Persistence. Dessen Repository kann Filterung und Gruppierung in einer Datenbankabfrage ausführen. Die UI benötigt nur die angeforderte Ergebnisseite. Kafka und der optionale Elasticsearch-Index liegen außerhalb des Lesepfads.

Die UI wird lokal am Loopback-Interface veröffentlicht. Für Liste und Auswertung leitet der Proxy Anfragen ohne Benutzerkennung des Aufrufers weiter. Beim Einzelabruf übernimmt die UI den vollständigen Buchungsschlüssel aus der gewählten Zeile.

## Technologiewahl für YAFS

Die erste Version verwendet Vue 3, TypeScript und Vite. Liste und Auswertung teilen sich die Filterkomponente. Die TypeScript-Typen bilden den HTTP-Vertrag einschließlich der Dezimalstrings für Geldbeträge ab. Vite baut die statischen Dateien für die lokale Auslieferung. Die Gründe für die Wahl und die betrachtete Alternative Next.js stehen in [ADR 0009](../../decisions/0009-umsatzoberflaeche-vue.md).

## Entwurf für den Lesevertrag

Der aktuelle [Persistence-Contract](../../../contracts/http/persistence.openapi.yaml) verlangt für die Buchungsliste einen konkreten Benutzer in `X-User-Id`. Für die GUI sind zwei zusätzliche GET-Operationen vorgesehen. So kann Persistence über den gesamten Bestand filtern, zählen und paginieren. Der Browser muss dafür keine Benutzer ermitteln.

- **Gemeinsame Liste** über `GET /api/v1/reporting/transactions`. Antwort und Seitenparameter folgen der bestehenden Buchungsliste einschließlich `userId` und `accountIban` je Zeile. Sortierung nach Buchungstag absteigend, dann nach Benutzer-ID, eigener IBAN und Zeilenhash jeweils aufsteigend.
- **Gemeinsame Auswertung** über `GET /api/v1/reporting/transaction-aggregates`. Filter und Summen beziehen sich auf dieselbe Buchungsmenge wie die gemeinsame Liste.
- **Detail** über das vorhandene `GET /api/v1/transactions/{transactionId}` mit `accountIban` und der `userId` der ausgewählten Buchung als `X-User-Id`. Diese ID bezeichnet den Eigentümer der Buchung. Jeder Aufrufer kann jedes angezeigte Detail öffnen.

| Teil | Vorschlag |
| --- | --- |
| Auswahl | Alle Benutzer sind eingeschlossen. Optional schränken `accountIban`, `from` und `to` Liste und Auswertung ein. Pflichtparameter `groupBy` erlaubt `category`, `counterparty` oder `purpose`. |
| Suche (GUI-07) | Beide Reporting-Operationen verwenden dieselben optionalen Parameter `q`, `allowTypos` (Standard `true`) und `uncategorizedOnly` (Standard `false`). Persistence wendet die Suchbedingungen vor Gruppierung, Zählung und Paginierung an. Ein leerer Suchtext lässt alle übrigen Filter wirken. |
| Umfang | `page` und `size` paginieren Gruppen mit denselben Grenzen wie bei der Liste. `totalGroups` zählt alle Gruppen. `totals` enthält `count`, `income`, `expenses`, `net` für alle gefilterten Buchungen. |
| Gruppen | `items` enthält pro Gruppe den Schlüssel `key` und dieselben vier Kennzahlen. `null` repräsentiert die Gruppe fehlender Angaben. Sortierung nach Ausgabenbetrag aufsteigend (größter Abfluss zuerst), bei Gleichstand nach Schlüssel in stabiler binärer Reihenfolge, fehlender Schlüssel zuletzt bei Gleichstand. |
| Präzision und Konsistenz | PostgreSQL summiert dezimal. Die API liefert Geldwerte als Dezimalstrings in EUR. Gruppenseite, Gruppenzahl und Gesamtsummen einer Antwort beziehen sich auf denselben Datenbankstand. |
| Leere und fehlerhafte Abfragen | Keine Treffer ergeben HTTP 200 mit leerer Seite, null Gruppen und Nullsummen. Eine Seite jenseits der letzten Gruppe ist leer und behält die Gesamtwerte. Ungültige Gruppierung, Filter und Paginierung ergeben wie bei der Liste HTTP 400 mit Problem Details. |

## Aufgaben und Prüfungen

1. **Vertrag und Beispiele (GUI-01 bis GUI-04).** Beide neuen Leseoperationen mit Erfolgs-, Leer- und Fehlerbeispielen in OpenAPI ergänzen. Die Gruppierungsregeln aus der Spec und die bestehende Betragsdarstellung abgleichen.
2. **Leseweg in Persistence (GUI-02 bis GUI-04).** Repository und HTTP-Controller erweitern. Mit PostgreSQL und synthetischen Daten benutzerübergreifende Ergebnisse, gleiche IBAN und gleicher Hash bei verschiedenen Benutzern, Kontofilter, Datumsgrenzen, exakte Dezimalwerte, leere Schlüssel, Nullbeträge, Gruppenpaginierung und Summen über alle Seiten prüfen. Generierten und zentralen OpenAPI-Vertrag vergleichen.
3. **Umsatzliste und lokale Auslieferung (GUI-01, GUI-02, GUI-04, GUI-05).** Frontend und Proxy anbinden. Im Browser die Liste bis zum Detail einer Buchung öffnen, zwischen Seiten wechseln und den Filter korrigieren. Start ohne Benutzerkonfiguration und Fehleranzeige bei unerreichbarer Persistence prüfen.
4. **Auswertung und Abnahme (GUI-03 bis GUI-06).** Gruppentabelle und Balken anschließen. Den Reiter „Verwaltung“ mit eigener Platzhalteransicht einbinden. Öffnen und Zurücknavigieren ohne Aufruf der Admin-API prüfen. Die Abnahmebeispiele mit gespeicherten synthetischen Buchungen im Compose-Stack durchspielen, einschließlich Ausfall von Classification und schneller Filterwechsel. Zusätzlich Darstellung auf schmalem Bildschirm, Tastaturbedienung und Produktionsbuild prüfen. Startanleitung und Architektur mit dem tatsächlich gelieferten Umfang aktualisieren.

5. **Händlersuche (GUI-07).** Die gemeinsamen Suchparameter im Vertrag und im PostgreSQL-Adapter beider Leseoperationen umsetzen. Treffer im Originalnamen, im Alias und ausschließlich im Zweck, fehlende Feldwerte, kurze Suchwörter, Vertipper und vertauschte Zeichen prüfen. Im Browser die Suche mit Konto, Zeitraum und fehlender Kategorie kombinieren und die Summen mit der Trefferliste vergleichen.
6. **Monatsansicht (GUI-08).** Die Kategorieauswertung mit inklusivem Monatsanfang und Monatsende sowie den gemeinsamen Such- und Kontofiltern abrufen. Für den Kreis alle Kategoriesummen über sämtliche Gruppenseiten berücksichtigen. Als Basis je Kategorie den Betrag von `expenses` verwenden. Die Auswahl der sichtbaren Kategorie-IDs lokal halten. Monatsgrenzen einschließlich Schaltjahr, Gutschriften, mehrere Gruppenseiten, ausgeblendete Kategorien sowie leere Auswahl und leeren Monat prüfen.
