# Offene Entscheidungen

Stand: 19.11.2026. Dieses Register bündelt offene fachliche bzw. technische
Entscheidungen. Es ist kein Auftrag, alle Punkte gleichzeitig zu implementieren.

## Bereits geklärt

Der Nutzer hat bei der SDD-Aufnahme bestätigt:

1. Eine ungültige Buchungszeile lehnt die Datei vor dem ersten Versand ab.
2. Wiederimporte dürfen weitere Kafka-Events erzeugen. PostgreSQL legt pro
   Benutzer, Konto und Zeilenhash höchstens einen Datensatz an und belässt ihn
   bei Wiederholungen unverändert (Q-05 entschieden).
3. Erfolg bedeutet Kafka-Bestätigung, nicht bereits erfolgte Speicherung.
4. Mehrere Konten je Bank werden vorgesehen; jeder Import erhält Kontobezug.
5. Nur ausdrücklich erkannte Informationszeilen werden ignoriert. Fehlender
   Betrag bei einer Buchungszeile ist ein Fehler.
6. Der Aufrufer übergibt die Benutzer-ID in einem HTTP-Header, damit alle
   Buchungen des Imports einer Person zugeordnet werden können.
7. Das MVP verarbeitet ausschließlich Buchungen in EUR.
8. Der Aufrufer gibt das CSV-Format verpflichtend an. Die Pflichtspalten
   werden gegen das gewählte Profil geprüft.
9. Die Buchungs-ID ist im MVP der SHA-256-Hash des vollständigen CSV-Datensatzes
   (Q-02 für das MVP entschieden). Siehe [ADR 0006](decisions/0006-csv-row-hash.md).
10. Das Konto wird aus der Datei ermittelt und als eigene IBAN mit der
    Benutzer-ID gespeichert (Q-01 entschieden). DKB liefert die IBAN pro
    Buchung, Volksbank im Vorspann. Der HTTP-Zielvertrag nutzt `X-User-Id`
    mit einer nicht leeren Benutzerkennung und braucht keine Kontoangabe.
11. Erst die Datei parsen und vollständig validieren, danach an Kafka senden.
    Bei Validierungsfehlern wird der Request abgelehnt und kein Event veröffentlicht.
12. Das MVP akzeptiert die belegten [DKB- und Volksbank-Profile](specs/001-csv-import/csv-profiles.md).
    Importdateien ohne Buchungen werden abgelehnt (Q-03).
13. Unbekannte Volksbank-Umsatztypen und Widersprüche zum Vorzeichen werden
    abgelehnt. Nullbeträge bleiben zulässig (Q-06).
14. HTTP 400 meldet einen Validierungsfehler vor dem Versand. Bei einem
    Versandfehler oder einem Timeout meldet HTTP 503 bestätigte, unbestätigte
    und unversuchte Events. Der Aufrufer darf dieselbe Datei erneut senden
    (Q-04). Details stehen in den [Importregeln](decisions/0003-import-validation-and-acknowledgement.md).

Für [Spec 002](specs/002-rule-based-classification/spec.md) ist außerdem
bestätigt, dass Classification jede Raw-Lieferung verarbeitet, dauerhaft
ungültige Events in die DLQ leitet und beim Neustart den zum Speicheradapter
passenden Regelstand lädt. Die [Dublettenbehandlung](decisions/0005-deduplication-in-persistence.md)
liegt bei Persistence.

- **Q-07 – Startkatalog für Spec 002 geklärt.** Neun Kategorien und 17
  [Startregeln](specs/002-rule-based-classification/starter-rules.md) sind
  bestätigt. Der [Enriched-Vertrag](../contracts/events/enriched-transaction.md)
  beschreibt Regel-ID und Konfigurationsversion.
- **Q-08 – für Spec 002 geklärt.** Jede Buchung wird ausschließlich mit
  ihren eigenen Feldern und dem aktiven Regelstand klassifiziert.
- **Q-10 – Startposition und Fehlerverhalten für Classification geklärt.**
  Die Consumer-Gruppe nutzt den gültigen bestätigten Offset oder den
  ältesten verfügbaren Offset. Ein endgültiger Verarbeitungsfehler
  beendet den Dienst und lässt den Batch unbestätigt. Dauerhaft ungültige
  Eingaben gelangen mit Originaleintrag und Fehler in die DLQ.
  Der lokale Wiederanlauf ist manuell. [ADR 0008](decisions/0008-classification-batch-failure.md)
- **Q-10 – für Spec 003 geklärt.** Startposition, Wiederholungen und DLQ
  sind in der [Kafka-Verarbeitung](specs/003-transaction-persistence/spec.md#kafka-verarbeitung)
  festgelegt.
- **Q-12 – für Spec 002 geklärt.** Die lokale Admin-API stellt CRUD über
  Loopback bereit. Der [HTTP-Vertrag](../contracts/http/classification-admin.openapi.yaml)
  beschreibt Ressourcen und Änderungsregeln.

## Für nachgelagerte Features klären

| ID | Frage | Betroffener Entwurf |
| --- | --- | --- |
| Q-09 | Wie werden der beschlossene Buchungsschlüssel und die Betragspräzision im PostgreSQL-Schema umgesetzt? Flyway für die Migration beim Anwendungsstart ist festgelegt. | Spec 003, Datenmodell und Migrationen. |

## Für später

| ID | Frage | Anlass |
| --- | --- | --- |
| Q-11 | Wie unterscheiden wir zwei echte Buchungen desselben Benutzers und Kontos, wenn die Bank beide als identische CSV-Zeile exportiert? | Sobald ein realer Fall auftritt, prüfen, welche Zusatzdaten oder Abgleichregeln die Buchungen unterscheiden. Im MVP werden identische Zeilen unter einem Schlüssel gespeichert. |

Neue Antworten zuerst hier als geklärt kennzeichnen und in die zuständige Spec,
Domänenregel oder den Contract übernehmen. Bedeutende Entscheidungen als ADR
begründen; keine konkurrierenden Regelkopien im Fragenregister pflegen.
