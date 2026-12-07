# Fachliches Modell

Stand: 19.11.2026. Fachliche Festlegungen und bestehende Repräsentationen werden
getrennt beschrieben. Die folgenden Regeln sind noch nicht durchgehend umgesetzt.

## Begriffe und Beziehungen

| Begriff | Bedeutung |
| --- | --- |
| Benutzer | Person, welcher die Umsätze in YAFS zugeordnet werden. Beim Import kommt ihre ID aus einem Pflicht-Header. Eine Person kann mehrere Konten haben. |
| Bank / Quelle | Herkunft eines Exports, derzeit DKB oder Volksbank. `source` enthält diese Herkunft, keine Kontoidentität. |
| Konto | Fachlicher Kontext einer Buchung. Mehrere Konten derselben Bank müssen unterstützt werden. Eine interne Kontoidentität und deren Übergabe sind noch festzulegen. |
| Buchung (`Transaction` im Java-Fachmodell) | Ein tatsächlicher Kontoumsatz. Zwei Buchungen können dieselben sichtbaren Werte besitzen und trotzdem verschieden sein. |
| Import | Verarbeitung einer CSV-Datei für genau einen Benutzer und ein Konto. Mehrere Imports können dieselbe Buchung enthalten. |
| Buchungszeile | CSV-Datensatz, der eine Buchung beschreibt und fachlich valide sein muss. |
| Informationszeile | Explizit als solche erkannter Datensatz ohne Buchung, etwa eine bekannte Abschlusszeile. Erkennungsregeln je Format sind noch offen. |
| RawTransaction | Vereinheitlichte Darstellung einer Buchung vor der Klassifizierung. „Raw“ bedeutet hier nicht die unveränderte CSV-Zeile. |
| EnrichedTransaction | Geplante Darstellung derselben Buchung mit zusätzlicher Klassifizierung. |
| Gegenpartei / `merchant` | Aus dem Export abgeleiteter Zahlungspartner. Kann auch eine Privatperson oder ein Arbeitgeber sein. |
| Kategorie | Fachliche Gruppe für klassifizierte Buchungen. Sie besitzt eine stabile Kennung und einen Anzeigenamen. |
| Klassifizierungsregel | Priorisierte Bedingungen für eine einzelne Buchung und die Kategorie, die bei einem Treffer zugewiesen wird. |
| Gegenpartei-Alias | Zuordnung einer Schreibweise zu einem einheitlichen Gegenparteinamen. |
| Regelstand | Gemeinsamer Stand der Kategorien, Klassifizierungsregeln und Gegenpartei-Aliase. |
| Klassifizierung | Kategoriezuordnung einer einzelnen Buchung anhand eines Regelstands. Ein Regeltreffer kann die Zuordnung begründen. |
| Wiederkehrende Zahlung | Geplante fachliche Klassifizierung; Abstände, Toleranzen und erforderliche Historie sind noch nicht definiert. |

Beziehung: Konto → viele Buchungen; Import → ein Konto und viele Zeilen;
dieselbe Buchung kann in mehreren Imports vorkommen. Ein Konto kann bei
aufeinanderfolgenden Imports unterschiedliche Exportzeiträume besitzen.

## Bestätigte Regeln

- **DOM-01 — Zuordnung:** Jeder Import ist einem Benutzer und einem Konto
  zugeordnet. Derselbe Benutzer kann mehrere Konten derselben Bank importieren.
- **DOM-02 — Präzision:** Beträge werden dezimal verarbeitet. Der aktuelle Code
  verwendet `BigDecimal`; Events verwenden einen Dezimalstring ohne festgelegte Skala.
  Das MVP akzeptiert ausschließlich EUR. Explizit andere Währungen sind ungültig.
- **DOM-03 — Validität:** Eine ungültige Buchungszeile führt zur Ablehnung der
  gesamten Datei vor Veröffentlichung. Es werden keine Ersatzdaten erfunden.
- **DOM-04 — Informationszeilen:** Nur ausdrücklich erkannte Informationszeilen
  dürfen ignoriert werden. Ein fehlender Betrag allein ist kein Nachweis dafür.
- **DOM-05 — Wiederimport:** Derselbe CSV-Datensatz ergibt dieselbe Buchungs-ID.
  Bei gleichem Benutzer, Konto und Zeilenhash bleibt der gespeicherte Datensatz
  unverändert. Die [MVP-Regel](decisions/0006-csv-row-hash.md) behandelt
  identisch exportierte Einzelbuchungen gemeinsam.
- **DOM-06 — Erfolg:** Die Importantwort bestätigt höchstens die tatsächlich
  von Kafka bestätigten Veröffentlichungen. Nachgelagerte Verarbeitung ist asynchron.

Entscheidungen: [Importregeln](decisions/0003-import-validation-and-acknowledgement.md),
[Benutzerkontext und Konto](decisions/0004-account-scoped-deduplication.md),
[Dubletten in Persistence](decisions/0005-deduplication-in-persistence.md).

## Bestehende Repräsentation

In [Ingestion](../services/ingest-service/src/main/java/com/yafs/ingest/domain/model/Transaction.java)
und [Persistence](../services/persistence-service/src/main/java/com/yafs/persistence/model/Transaction.java)
heißt das Java-Fachmodell `Transaction`. Ingestion ergänzt die Benutzer-ID
und EUR beim Erstellen des Raw-Events. Persistence hält die Anreicherung und
den Speicherzeitpunkt zusammen mit den Buchungsdaten vor.
Das [Buchungsmodell](../contracts/events/transaction-mvp.md) beschreibt die Form
des Kafka-Payloads.

## Buchung, Import und Event sind verschiedene Identitäten

Eine erneute Zustellung desselben Events ist ein Transportfall. Ein erneuter
CSV-Import derselben Buchung ist ein fachlicher Wiederimport. Im MVP deckt
derselbe Datenbankschlüssel beide Fälle ab, wenn Benutzer, Konto und
der Hash des CSV-Datensatzes gleich bleiben.

Der Regelstand enthält die konfigurierbaren Kategorien, Regeln und Aliase.
Die Klassifizierung ist die daraus berechnete Zuordnung für eine Buchung.
Der [Entwurf zu Spec 002](specs/002-rule-based-classification/spec.md)
beschreibt Verwaltung und Gültigkeit des Regelstands.

Weitere offene Regeln stehen in [offene Entscheidungen](open-questions.md).
