# Gemeinsames Buchungsmodell für das MVP

Gemeinsame Buchungsfelder von RawTransaction und EnrichedTransaction.
Die Tabelle beschreibt neu erzeugte Events. Bei älteren Events können die
nachträglich ergänzten Felder `userId` und `accountIban` beim Lesen null sein.

| Feld | Darstellung | Bedeutung |
| --- | --- | --- |
| `transactionId` | String, Pflicht | SHA-256-Zeilenhash gemäß [ADR 0006](../../docs/decisions/0006-csv-row-hash.md). Zusammen mit Benutzer und Konto eindeutig gespeichert. |
| `userId` | String, Pflicht | Kennung aus `X-User-Id`. Gilt für alle Buchungen des Imports. |
| `accountIban` | String, Pflicht | Eigene IBAN aus dem Export. Dient zusammen mit `userId` zum Filtern und Abgleichen von Buchungen. |
| `bookingDate` | ISO-Datum, Pflicht | Buchungstag als `YYYY-MM-DD`. Ermöglicht Auswertungen nach Zeiträumen. |
| `amount` | Dezimalstring, Pflicht | Betrag mit Vorzeichen und Dezimalpunkt. Minus für Abgang, Plus für Zugang. Null bleibt als Betrag erhalten. |
| `currency` | String, Pflicht | Für das MVP immer `EUR`. |
| `counterpartyName` | String oder null | Zahlungspartner aus Sicht des eigenen Kontos. Kann als Klassifizierungshinweis fehlen. |
| `purpose` | String oder null | Verwendungszweck aus der CSV. Kann als Klassifizierungshinweis fehlen. |

Ingestion ordnet die Bankspalten diesen Feldern zu. Die früheren Felder
`timestamp`, `merchant` und `description` entsprechen dem
Buchungstag, der Gegenpartei und dem Verwendungszweck. Der Name `bookingDate`
hält fest, dass der Export einen Kalendertag liefert. Das ausgewählte Bankprofil
bleibt Eingabe der Ingestion. Für die vorgesehenen Buchungsauswertungen genügt
die eigene IBAN, zusammen mit Datum, Betrag und Währung.

Classification übernimmt die gemeinsamen Werte und ergänzt die Kategorie.
Sie kann Name und Verwendungszweck zusammen oder einzeln verwenden.
Kategorien und Regeln für fehlende Hinweise gehören in
[Spec 002](../../docs/specs/002-rule-based-classification/spec.md).
Gegenpartei-IBAN, Wertstellung, Saldo, Referenzen und Wiederkehrerkennung
können bei konkretem Bedarf ergänzt werden.

Die [CSV-Profile](../../docs/specs/001-csv-import/csv-profiles.md) zeigen, woher
die Felder kommen. Die Avro-Schemas verwenden Aliasnamen für die umbenannten
Felder. Downstream-Consumer mit dem alten Schema benötigen vor der Umstellung
ein Update, um neue Events lesen zu können.
