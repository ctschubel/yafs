# CSV-Profile für DKB und Volksbank

Grundlage sind je ein lokales Beispiel aus DKB und Volksbank. Beide Dateien
verwenden UTF-8 mit BOM und Semikolon als Trennzeichen. Die Tabelle beschreibt
den MVP-Umfang anhand dieser Profile. Sie enthält keine Kontodaten oder
Originalumsätze.

| Zielwert | DKB | Volksbank |
| --- | --- | --- |
| Eigenes Konto (`accountIban`) | Zweites Feld der erforderlichen Vorspannzeile `Girokonto`. | `IBAN Auftragskonto` in den Buchungszeilen. Alle Zeilen müssen dasselbe Konto ausweisen. |
| Buchungstag (`bookingDate`) | `Buchungsdatum`, mit zweistelligem Jahr. | `Buchungstag`, mit vierstelligem Jahr. |
| Betrag (`amount`) | `Betrag (€)` mit Vorzeichen. | `Betrag` mit Vorzeichen. |
| Währung (`currency`) | Die Spalte `Betrag (€)` weist EUR aus. | `Waehrung` muss EUR sein. |
| Verwendungszweck (`purpose`) | `Verwendungszweck`. | `Verwendungszweck`. |
| Gegenpartei (`counterpartyName`) | Bei `Ausgang` der Empfänger, bei `Eingang` der Zahlungspflichtige. | `Name Zahlungsbeteiligter`. |

Benutzer (`userId`) und Format kommen aus dem HTTP-Request. Der Zeilenhash
folgt [ADR 0006](../../decisions/0006-csv-row-hash.md). Die Spalten für Datum,
Betrag und die benötigten Klassifizierungshinweise gehören zum Profil. Ein
leerer Gegenparteiname allein macht eine Buchung nicht ungültig. Volksbank hatte
im Beispiel bei einer von 24 Buchungen keinen Namen. Beide Beispiele enthielten
Verwendungszwecke für alle Buchungen.
Die Feldbedeutung steht im [gemeinsamen Buchungsmodell](../../../contracts/events/transaction-mvp.md).

Das **eigene Konto** ist bei einer Ausgabe das belastete Konto und bei einer
Einnahme das gutgeschriebene Konto. Es dient zur Filterung in PostgreSQL.
Die separate IBAN der Gegenpartei eignet sich für das MVP nicht als Pflichtwert.
Die Volksbank-Spalte dafür war durchgehend leer. Die DKB-Spalte `IBAN` enthielt
in 25 Buchungen acht verschiedene Werte. Sie taugt damit nicht als gemeinsames
Exportkonto. Die Volksbank-IBAN des Auftragskontos war in allen 24 Buchungen identisch.

Der Volksbank-Header beginnt direkt in der Datei. Der DKB-Header folgt auf
einen Vorspann mit genau einer `Girokonto`-Zeile. Angaben zu `Zeitraum:`
und `Kontostand vom …`, Leerzeilen und ein einzelnes leeres Feld in
Anführungszeichen (`""`) sind im Vorspann zulässig und werden übersprungen.

Der Parser akzeptiert UTF-8 mit optionaler BOM. Volksbank verwendet strikt
`dd.MM.uuuu`. DKB verwendet strikt `dd.MM.yy` für die Jahre 2000 bis
2099. Der Import ignoriert Leerzeilen und eine Volksbank-Zeile mit leerem Betrag und
`Abschluss` im Feld `Buchungstext`. Die letztere Regel ist aus der
vorhandenen synthetischen Testdatei abgeleitet. Jede andere Datenzeile
braucht einen Betrag. Dateien ohne Buchungen werden abgelehnt.

Bei DKB sind `Eingang` und `Ausgang` die unterstützten Umsatztypen.
Ein negativer Eingang oder positiver Ausgang ist ungültig. Ein Betrag
von null ist bei beiden Richtungen zulässig.
