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

## Für nachgelagerte Features klären

| ID | Frage | Betroffener Entwurf |
| --- | --- | --- |
| Q-07 | Welche Kategorien, Händlerregeln, Prioritäten und Fallbacks gelten? Wie werden Regelversion und erneute Anreicherung nachvollziehbar? | Spec 002, EnrichedTransaction. |
| Q-08 | Gehört die Erkennung wiederkehrender Zahlungen ins erste lauffähige Inkrement? Falls ja: welche Historie, Intervalle und Toleranzen? | Spec 002, erforderlicher Zustand und Konto-Partitionierung. |
| Q-09 | Wie werden der beschlossene Buchungsschlüssel, Betragspräzision, Migrationen und Korrekturregeln in PostgreSQL umgesetzt? Wann wird ein Kafka-Offset bestätigt? | Spec 003, Datenmodell, Consumer-Idempotenz. |
| Q-10 | Welche Fehler werden wiederholt, angehalten oder dauerhaft zur Bearbeitung abgelegt? | Consumer-Fehlerstrategie und gegebenenfalls DLQ-Verträge. Die frühere pauschale Retry/DLQ-Tabelle ist keine implementierte Garantie. |

## Für später

| ID | Frage | Anlass |
| --- | --- | --- |
| Q-11 | Wie unterscheiden wir zwei echte Buchungen desselben Benutzers und Kontos, wenn die Bank beide als identische CSV-Zeile exportiert? | Sobald ein realer Fall auftritt, prüfen, welche Zusatzdaten oder Abgleichregeln die Buchungen unterscheiden. Im MVP werden identische Zeilen unter einem Schlüssel gespeichert. |

Neue Antworten zuerst hier als geklärt kennzeichnen und in die zuständige Spec,
Domänenregel oder den Contract übernehmen. Bedeutende Entscheidungen als ADR
begründen; keine konkurrierenden Regelkopien im Fragenregister pflegen.
