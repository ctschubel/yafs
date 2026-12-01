# CSV-Profile für DKB und Volksbank

Grundlage sind je ein lokales Beispiel aus DKB und Volksbank. Beide Dateien
verwenden UTF-8 mit BOM und Semikolon als Trennzeichen. Die Tabelle beschreibt
den MVP-Umfang anhand dieser Profile. Sie enthält keine Kontodaten oder
Originalumsätze.

| Zielwert | DKB | Volksbank |
| --- | --- | --- |
| Eigenes Konto (`accountIban`) | `IBAN Auftragskonto` in den Buchungszeilen. Alle Zeilen müssen dasselbe Konto ausweisen. | Konto-IBAN im Vorspann der Datei. Im Beispiel steht sie im zweiten Feld des Datensatzes mit der Kontobezeichnung `Girokonto`. |
| Buchungstag (`bookingDate`) | `Buchungstag`, mit vierstelligem Jahr. | `Buchungsdatum`, im Beispiel mit zweistelligem Jahr. |
| Betrag (`amount`) | `Betrag` mit Vorzeichen. | `Betrag (€)` mit Vorzeichen. |
| Währung (`currency`) | `Waehrung` muss EUR sein. | Die Spalte `Betrag (€)` weist EUR aus. |
| Verwendungszweck (`purpose`) | `Verwendungszweck`. | `Verwendungszweck`. |
| Gegenpartei (`counterpartyName`) | `Name Zahlungsbeteiligter`. | Bei `Ausgang` der Empfänger, bei `Eingang` der Zahlungspflichtige. |

Benutzer (`userId`) und Format kommen aus dem HTTP-Request. Der Zeilenhash
folgt [ADR 0006](../../decisions/0006-csv-row-hash.md). Die Spalten für Datum,
Betrag und die benötigten Klassifizierungshinweise gehören zum Profil. Ein
leerer Gegenparteiname allein macht eine Buchung nicht ungültig. DKB hatte im
Beispiel bei einer von 24 Buchungen keinen Namen. Beide Beispiele enthielten
Verwendungszwecke für alle Buchungen.
Die Feldbedeutung steht im [gemeinsamen Buchungsmodell](../../../contracts/events/transaction-mvp.md).

Das **eigene Konto** ist bei einer Ausgabe das belastete Konto und bei einer
Einnahme das gutgeschriebene Konto. Es dient zur Filterung in PostgreSQL.
Die separate IBAN der Gegenpartei eignet sich für das MVP nicht als Pflichtwert.
Die DKB-Spalte dafür war durchgehend leer. Die Volksbank-Spalte `IBAN` enthielt
in 25 Buchungen acht verschiedene Werte. Sie taugt damit nicht als gemeinsames
Exportkonto. Die DKB-IBAN des Auftragskontos war in allen 24 Buchungen identisch.

Der DKB-Header beginnt direkt in der Datei. Bei Volksbank steht der Header
hinter einem Vorspann mit Kontodaten, Kontostand und Leerzeilen. Parser müssen
den zum gewählten Profil gehörenden Header finden und den Vorspann getrennt
verarbeiten. Die Datei enthält genau ein Exportkonto. Bei fehlender oder
widersprüchlicher Kontoangabe ist keine sichere Zuordnung möglich.

Der Parser akzeptiert UTF-8 mit optionaler BOM. DKB verwendet strikt
`dd.MM.uuuu`. Volksbank verwendet strikt `dd.MM.yy` für die Jahre 2000 bis
2099. Der Vorspann des Volksbank-Profils enthält die Zeile `Girokonto`
mit der eigenen IBAN. Leerzeilen und `Kontostand vom …` sind dort zulässig.
Der Import ignoriert Leerzeilen und eine DKB-Zeile mit leerem Betrag und
`Abschluss` im Feld `Buchungstext`. Die letztere Regel ist aus der
vorhandenen synthetischen Testdatei abgeleitet. Jede andere Datenzeile
braucht einen Betrag. Dateien ohne Buchungen werden abgelehnt.

Bei Volksbank sind `Eingang` und `Ausgang` die unterstützten Umsatztypen.
Ein negativer Eingang oder positiver Ausgang ist ungültig. Ein Betrag
von null ist bei beiden Richtungen zulässig.
