# 001: Zuverlässiger CSV-Import

Status: Ingestion implementiert und mit lokaler Kafka- und Schema-Registry
geprüft. Downstream-Verarbeitung ist in den Specs 002 und 003 beschrieben.

## Ziel und Umfang

Bankumsätze in EUR aus unterstützten deutschen DKB-/Volksbank-Exportprofilen
einem Benutzer und einem Konto zuordnen, vor Veröffentlichung vollständig
validieren und als RawTransaction nach Kafka veröffentlichen. Mehrere Konten
derselben Bank sind vorgesehen. PostgreSQL fängt doppelte Buchungen ab.

Nicht enthalten: Kategorien, Wiederkehrerkennung, abgeschlossene Speicherung,
Reporting, Benutzerverwaltung, Multi-Currency-Verarbeitung oder ein asynchrones
Importjob-API. Eine spätere Bank-API-Anbindung ist eine mögliche Erweiterung,
keine Voraussetzung dieses Features.

## Ein- und Ausgaben

Bestehender Einstieg: `POST /api/v1/transactions/import`, CSV als `text/plain`.
Der Aufrufer übergibt die Benutzer-ID in `X-User-Id`. Ingestion ermittelt die
eigene IBAN aus der Datei und ordnet alle Buchungen dieser Kombination zu.
Bei DKB ist die `Girokonto`-Zeile im Vorspann erforderlich. Volksbank
liefert die eigene IBAN in `IBAN Auftragskonto` pro Buchung.
Der Aufrufer gibt das CSV-Profil über `format` an. Die vorgesehenen Werte
sind `dkb` und `voba`. Der
[HTTP-Vertrag](../../../contracts/http/ingestion.openapi.yaml) beschreibt
den Endpunkt und seine Antworten.

Ausgang: [RawTransaction](../../../contracts/events/raw-transaction.md) auf
`raw-transactions`. Benutzer und Konto müssen bis zur Speicherung nachvollziehbar
bleiben. Ingestion vergibt den SHA-256-Hash des vollständigen CSV-Datensatzes
als Buchungs-ID gemäß [ADR 0006](../../decisions/0006-csv-row-hash.md).
Persistence nutzt die Kombination aus Benutzer, eigener IBAN und Hash.
Die Bankprofile mappen in ein [gemeinsames Buchungsmodell](../../../contracts/events/transaction-mvp.md).
Spaltenzuordnung und Kontoermittlung stehen in den [CSV-Profilen](csv-profiles.md).

Ein Erfolgsergebnis zählt Kafka-bestätigte Events. Veröffentlichungen können
auch bereits gespeicherte Buchungen betreffen. Ignorierte Informationszeilen
sind getrennt ausweisbar. Bei einem Validierungsfehler meldet HTTP 400
den ersten Fehler. Versandfehler oder Timeouts liefern HTTP 503 mit
bestätigten, unbestätigten und unversuchten Events.

## Akzeptanzkriterien

| ID | Überprüfbares Sollverhalten | Stand / erforderlicher Nachweis |
| --- | --- | --- |
| IMP-01 | Alle Buchungen erhalten die Benutzer-ID aus `X-User-Id` und die eigene IBAN nach den CSV-Profilregeln. Fehlende Benutzer-ID, fehlende oder ungültige Kontoangaben sowie mehrere Exportkonten führen zur Ablehnung vor dem Versand. | Parser-, Service- und HTTP-Prüfungen. |
| IMP-02 | Die Formatangabe wählt das CSV-Profil. Eine fehlende oder unbekannte Angabe lehnt den Import vor dem Versand ab. Die Pflichtspalten des angegebenen Profils müssen zur Datei passen. Begriffe in Datenzeilen haben keinen Einfluss auf die Auswahl. | Factory- und Parser-Tests. |
| IMP-03 | Vor dem ersten Versand sind alle Buchungszeilen geprüft. Bei einer ungültigen Buchungszeile wird die Datei abgelehnt, keine Buchung daraus versendet und die fehlerhafte Zeile mit Grund identifizierbar gemeldet. Datumswerte werden strikt geprüft und nicht ersetzt. | Unit-Tests und Offset-Prüfung mit Kafka. |
| IMP-04 | Nur anhand expliziter Profilregeln erkannte Informationszeilen werden ignoriert. Ein fehlender Betrag bei einer Buchungszeile lehnt die Datei ab. Physisch leere Zeilen werden nicht als Buchungszeilen gezählt. | Parser-Tests. |
| IMP-05 | Unterstützte Buchungen werden ohne Betragsrundung oder Vorzeichenverlust normalisiert. Das Datum ist der Buchungstag. Gegenpartei und Verwendungszweck werden übernommen, soweit vorhanden. Ein expliziter Betrag in einer anderen Währung als EUR ist ein Validierungsfehler und führt zur Ablehnung vor dem Versand. | Parser- und Mappingtests. |
| IMP-06 | Vollständiger Erfolg setzt Kafka-Bestätigung aller für den Import zu veröffentlichenden Events voraus. Der Zähler beschreibt bestätigte Events. Fehler oder ein unklarer Ausgang erscheinen nicht als vollständiger Erfolg. | Teilbestätigung im Unit-Test. HTTP-Prüfungen mit und ohne Broker. |
| IMP-07 | Ein unveränderter CSV-Datensatz ergibt denselben SHA-256-Hash, auch an anderer Position oder in einem überlappenden Export. Wiederholte Events dürfen veröffentlicht werden. | Parser- und Wiederimporttest. Identische Einzelbuchungen siehe Q-11. |
| IMP-08 | Neustart, Parallelität und Wiederholung nach unklarem Kafka-Ausgang ändern den Hash eines unveränderten Datensatzes nicht. PostgreSQL prüft Eindeutigkeit je Benutzer, Konto und Hash gemäß PER-02. | Hash ist für unveränderten Originaltext reproduzierbar. Datenbankprüfung folgt mit Spec 003. |
| IMP-09 | Der Import ist über die tatsächliche Quarkus-Resource mit CDI, Serialisierung und Kafka erreichbar. Fehlerantworten bleiben auch bei Sonderzeichen gültiges JSON. | Quarkus-Build und HTTP-/Kafka-Test mit Schema Registry. |

## Beispiele für die Prüfung

| Szenario | Erwartung |
| --- | --- |
| Gültige CSV ohne Benutzer-ID im Header | Keine Veröffentlichung. Die API meldet die fehlende Zuordnung. |
| Neue gültige Buchung über `-27,00` für Konto A | Betrag `-27.00` numerisch unverändert, korrektes Datum; Erfolg erst nach Brokerbestätigung. |
| Eine DKB-Buchung weist nach der Währungsspalte USD aus | Die Datei wird vor dem Versand mit einem identifizierbaren Validierungsfehler abgelehnt. |
| Drei Buchungszeilen, die zweite enthält `31.02.26` | Datei mit identifizierbarem Zeilenfehler abgelehnt; kein Versand. |
| Volksbank-Datei mit Formatangabe `voba` und `Transfer DKB` im Verwendungszweck | Die Datei wird nach dem Volksbank-Profil geprüft. |
| DKB-Datei ohne `Girokonto`-Zeile, mit Gegenpartei-IBAN in den Buchungen | Ablehnung vor dem Versand, da die eigene IBAN fehlt. |
| Volksbank-Datei ohne Formatangabe oder mit Angabe DKB und fehlenden DKB-Pflichtspalten | Ablehnung vor dem Versand mit einem konkreten Formatfehler. |
| Unbekannte Zeile mit fehlendem Betrag | Fehler; kein pauschales Ignorieren. |
| Explizit im Profil definierte Informationszeile | Als solche ignoriert; keine erfundene Null-Buchung. |
| Dieselbe Datei erneut für Konto A | Dieselben Buchungs-IDs. Erneut bestätigte Veröffentlichungen zählen in der API. Persistence belässt bestehende Datensätze unverändert. |
| Unveränderte Zeile in einem überlappenden Export an anderer Position | Derselbe Zeilenhash. Persistence belässt den vorhandenen Datensatz unverändert. |
| Zwei tatsächliche Buchungen desselben Benutzers und Kontos mit identischem CSV-Text | Im MVP derselbe Schlüssel und ein gespeicherter Datensatz. Die spätere Unterscheidung steht als Q-11 im Fragenregister. |
| Gleichlautende Buchung auf Konto B | Wird nicht wegen einer Buchung von Konto A unterdrückt. |
| Ein Versand bestätigt, danach Timeout | HTTP 503 mit einem bestätigten, einem unbestätigten Event und der Anzahl nicht versuchter Sends. Derselbe Import kann erneut gesendet werden. |

Diese Beispiele definieren noch keine atomare Veröffentlichung bei Brokerfehlern.
Die Zeilennummer zählt ab Dateianfang einschließlich Vorspann, Header und
Leerzeilen. Eine Datei ohne Buchungen wird abgelehnt.

Die Validierungsantwort nennt den ersten Fehler und seine Zeilennummer,
soweit bekannt. Sie meldet null bestätigte Veröffentlichungen. Damit kann der Aufrufer die Datei korrigieren und erneut einreichen.

## Entscheidungs- und Implementierungsbezug

- Regeln: [Domäne](../../domain.md), [Constitution](../../constitution.md).
- Entscheidungen: [ADR 0003](../../decisions/0003-import-validation-and-acknowledgement.md),
  [ADR 0004](../../decisions/0004-account-scoped-deduplication.md),
  [ADR 0005](../../decisions/0005-deduplication-in-persistence.md),
  [ADR 0006](../../decisions/0006-csv-row-hash.md).
- Abweichungen/Nachweise: [Bestandsaufnahme](../../current-state.md).
- Umsetzung: [Plan](plan.md), [Aufgaben](tasks.md).

Build- und Laufzeitnachweise sind in den [Aufgaben](tasks.md) dokumentiert.
