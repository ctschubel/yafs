# Technischer Plan für Spec 003

## Modul und Grenzen

Die Spring-Boot-Anwendung im Modul `services/persistence-service` verbindet
den Kafka-Eingang und die lesende HTTP-Schnittstelle über das fachliche
`TransactionRepository` mit PostgreSQL. Die REST-Controller liegen unter
`appservices.rest`, der Kafka-Eingang und der PostgreSQL-Adapter unter
`repository.impl` und die Verdrahtung unter `config`. `model` enthält das
fachliche Modell und `model.rest` die HTTP-Antworttypen. Das Repository bietet
`insertIfAbsent`, `findById` und `findAll`. Der PostgreSQL-Adapter verwendet
Spring `JdbcClient` und bildet JDBC-Ergebniszeilen direkt auf das Fachmodell ab.
Die Klassifizierungswerte kommen aus dem Enriched-Event.

## Fachliches Modell und PostgreSQL (PER-01, PER-02, PER-04)

Flyway legt in der ersten versionierten SQL-Migration die Tabelle `bookings`
an und prüft beim Start die Migrationshistorie. Der JDBC-Adapter verwendet
dasselbe Schema und dieselben Buchungsschlüssel. Die Integrationstests prüfen,
dass die SQL-Abfragen auf dem migrierten Schema funktionieren.

| Gruppe | Spalten und SQL-Typen |
| --- | --- |
| Schlüssel | `user_id`, `account_iban`, `transaction_id` als `text`. Ein Ausschluss-Constraint sichert die Eindeutigkeit des vollständigen Tupels. |
| Buchungswerte | `booking_date` als `date`, `amount` als `numeric`, `currency` als `text`, `counterparty_name` und `purpose` als nullable `text`. |
| Anreicherung | `merchant_normalized` und `category` als `text`, `is_recurring` als `boolean`, `classification_config_version` und `classification_rule_id` als nullable `text`. |
| Verarbeitungszeit | `stored_at` als `timestamptz` mit PostgreSQL-Mikrosekundenpräzision. Der Listener erfasst den UTC-Zeitpunkt unmittelbar vor dem Einfügeversuch. |

`TransactionKey` enthält die drei unveränderten Identitätsfelder aus dem Event.
`Transaction` verwendet `LocalDate` für den Buchungstag, `BigDecimal` für den
Betrag und `Instant` für die Verarbeitungszeit. Optionale Werte behalten
ihren Nullzustand. Die erste Migration setzt `NOT NULL` für die erforderlichen
Felder und indexiert den Benutzerfilter. Hashindizes halten ihre Einträge
auch für lange opake Benutzer-IDs klein.

Der PostgreSQL-Adapter überträgt Buchungstage als ganzzahligen Tagesabstand
zu `1970-01-01`. SQL wandelt den Wert beim Einfügen in `DATE` und beim
Abruf in den Tagesabstand zurück. So bleiben auch von der Java-`LocalDate`-
Darstellung unterstützte Daten am Beginn des Jahresbereichs und um den
gregorianischen Kalenderwechsel exakt erhalten.

`numeric` ohne feste Präzision und Skala erhält den exakten Dezimalwert.
Der CSV-Import publiziert ganze Beträge oder Beträge mit bis zu zwei
Nachkommastellen. Der bestehende Enriched-Vertrag erlaubt weitere
Nachkommastellen. Die PostgreSQL-Obergrenzen sind 131.072 Stellen vor und
16.383 Stellen nach dem Dezimalpunkt. Werte außerhalb dieser Grenzen und
Textwerte mit NUL-Zeichen gehen als `INVALID_TRANSACTION` in die DLQ.

Der PostgreSQL-Adapter führt einen atomaren Insert mit
`ON CONFLICT ON CONSTRAINT bookings_identity DO NOTHING` aus. PostgreSQL
prüft über einen Hashindex mögliche Treffer und vergleicht danach alle drei
Schlüsselfelder auf Gleichheit. Verschiedene Tupel bleiben auch bei einem
Treffer im selben Hashwert eigenständige Buchungen. Die Adapter-Transaktion
endet mit Commit vor dem Rücksprung zum Listener.
Der Rückgabewert meldet, ob der Datensatz eingefügt wurde. Bei einem
konkurrierenden Insert bleibt der bereits gespeicherte Datensatz mit
seiner Anreicherung und Verarbeitungszeit vollständig erhalten.

## Kafka-Verarbeitung (PER-03, PER-07)

Spring Kafka konsumiert `enriched-transactions` mit einem Record-Listener und
dem standardmäßigen Confluent-Avro-Deserializer. Die Consumer-Gruppe setzt
Offsets über den Listener-Container beziehungsweise dessen
Fehlerbehandlung fort. Automatischer Offset-Commit ist aus. `earliest` ist die
Startposition, falls kein gültiger bestätigter Offset vorliegt.

Der Listener prüft den [Enriched-Vertrag](../../../contracts/events/enriched-transaction.md)
und übergibt das fachliche Modell an den Adapter. Nach einer erfolgreichen
DB-Transaktion, einschließlich eines Duplikats, darf der Container den
Eingangsoffset bestätigen. Ein Replay nach erfolgreichem Commit und vor
bestätigtem Offset ist über den eindeutigen Buchungsschlüssel sicher.

Dauerhaft ungültige Records folgen dem
[DLQ-Vertrag](../../../contracts/events/persistence-dead-letter.md). Der
Kafka-Eingang hält die ursprünglich gelieferten Bytes für den Fehlerausgang
verfügbar. Der Fehlerpfad gilt erst nach bestätigtem Versand des
DLQ-Records als abgeschlossen. Vorübergehende PostgreSQL-,
Schema-Registry- und DLQ-Versandfehler lassen den Offset offen und werden
mit Backoff wiederholt. Ein endgültiger Infrastrukturfehler darf zur
Beendigung der Verarbeitung führen, solange der Eingangsoffset offen bleibt.

## HTTP und generierte API-Beschreibung (PER-05, PER-06)

Der [HTTP-Vertrag](../../../contracts/http/persistence.openapi.yaml)
definiert Ressourcen, Filter, Sortierung, Seiten und Fehler. Die Controller
verwenden den Buchungsschlüssel für den Einzelabruf und eine `TransactionQuery`
für die Liste. Der PostgreSQL-Adapter bindet den vollständigen Schlüssel für
den Einzelabruf. Liste und Gesamtzahl verwenden dieselben SQL-Filter für
Benutzer, Konto und inklusive Datumsgrenzen. Die Listenabfrage sortiert nach
Buchungstag absteigend sowie nach IBAN und Zeilenhash aufsteigend. Treffer
und Gesamtzahl kommen aus einer lesenden PostgreSQL-Transaktion mit
`REPEATABLE READ`. Die Antwort bildet den exakten Dezimalbetrag als JSON-String ab.

Springdoc stellt `/v3/api-docs` und `/v3/api-docs.yaml` bereit. Swagger UI ist
wie bei Classification über `/swagger-ui.html` erreichbar.

## Verifikation und Abnahme

| Kriterien | Prüfung |
| --- | --- |
| PER-01, PER-02, PER-04 | PostgreSQL-Testcontainer mit Flyway und dem JDBC-Adapter. Erststart, Neustart, unveränderte Original- und Anreicherungsfelder, genaue Dezimalwerte, parallele Inserts und unabhängige Benutzer- bzw. Kontoschlüssel prüfen. |
| PER-03, PER-07 | Testcontainer für Kafka, Schema Registry und PostgreSQL. Einen DB-Fehler, Registry-Ausfall und fehlgeschlagenen DLQ-Versand auslösen, offenen Offset prüfen und die Wiederverarbeitung nach Wiederherstellung bestätigen. |
| PER-05, PER-06 | Einzelabruf und Liste im Benutzer- und Kontokontext, Filtergrenzen, Seitengrenzen und Fehlerantworten prüfen. Generierte JSON-/YAML-Operationen mit dem zentralen HTTP-Vertrag abgleichen und Swagger UI prüfen. |
| Durchgängiger Ablauf | Synthetisches Avro-Event senden und per GET lesen. Erneut mit anderer Kategorie senden und die unveränderte Buchung über Einzelabruf und Liste nachweisen. |

Modultests und Paketierung werden im Maven-Reactor für Persistence und
seine Abhängigkeiten ausgeführt. Die Prüfergebnisse stehen bei den
[Aufgaben](tasks.md).
