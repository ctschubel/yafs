# ADR 0005: Dubletten in Persistence abfangen

Beschlossen am 19.11.2026 für das MVP. Diese Entscheidung ersetzt den
früheren Beschluss zum Überspringen vor Kafka in
[ADR 0004](0004-account-scoped-deduplication.md).

## Entscheidung

- Ingestion vergibt die Buchungs-ID gemäß [ADR 0006](0006-csv-row-hash.md).
  Bei Wiederimport oder Retry darf derselbe CSV-Datensatz erneut als Event
  veröffentlicht werden.
- Classification reicht die Buchungs-ID unverändert weiter.
- Persistence sichert die Eindeutigkeit in PostgreSQL auch bei paralleler
  Verarbeitung ab. Erneute Lieferung derselben Buchung erzeugt keinen zweiten
  Datensatz und ändert den bestehenden nicht.
- Die Importantwort zählt Kafka-bestätigte Veröffentlichungen. Sie kann auch
  Events für bereits gespeicherte Buchungen enthalten.

## Konsequenzen

Ingestion braucht für diese Regel kein Verzeichnis bereits veröffentlichter
Buchungen. Wiederholte Events können erneut durch Classification laufen.
Der eindeutige Datenbankschlüssel besteht aus Benutzer, Konto und der
Buchungs-ID aus dem Event. Die Grenzen des Zeilenhashs und die spätere
Unterscheidung identischer Datensätze stehen in ADR 0006.

Für die Prüfung gelten [IMP-06 bis IMP-08](../specs/001-csv-import/spec.md)
und [PER-02](../specs/003-transaction-persistence/spec.md).
