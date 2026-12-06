# 002: Regelbasierte Klassifizierung

Status – erstes Inkrement umgesetzt. Die Prüfnachweise stehen in den
[Aufgaben](tasks.md). Für dieses Inkrement ist keine Migration eines
YAFS-Buchungsbestands vorgesehen.

## Ziel und erster Umfang

Classification ordnet jeder gültigen Buchung genau eine Kategorie zu und
ergänzt eine normalisierte Gegenpartei, soweit der Name aus der Buchung
hervorgeht. Stabile Kategorie-IDs ermöglichen spätere Aggregationen. Die
verwendete Konfiguration und die zutreffende Regel machen das Ergebnis
nachvollziehbar. Die Klassifizierung einer Buchung hängt ausschließlich
von ihren eigenen Feldern und dem verwendeten Regelstand ab.

Das erste Inkrement umfasst deterministische Regeln und eine globale
CRUD-Administration an der laufenden Einzelinstanz per HTTP. UI, benutzerspezifische
Regeln, automatische Wiederkehrerkennung und die nachträgliche Änderung
gespeicherter Kategorien sind mögliche Folgefunktionen. CSV-Parsing liegt bei
Ingestion, dauerhafte Buchungsspeicherung und Auswertungen liegen außerhalb
dieses Features.

## Katalog und Regeln

- Eine Kategorie hat eine stabile ID und einen änderbaren Anzeigenamen. Eine
  stillgelegte Kategorie darf von aktiven Regeln nicht mehr verwendet werden.
  Ihre ID bleibt im Katalog reserviert. `uncategorized` („Nicht kategorisiert“)
  ist als Rückfallkategorie immer verfügbar.
- Die Kategorien sind flach. Einnahme, Ausgabe und Nullbetrag ergeben sich
  aus dem Betrag und können unabhängig von der Kategorie ausgewertet werden.
  Der [beschlossene Startkatalog](starter-rules.md) legt die neun
  mitgelieferten Kategorien, die Namenszuordnungen und die 17 Regeln fest.
- Gegenparteiname und Verwendungszweck werden für den Vergleich vereinheitlicht.
  Bekannte Namensvarianten lassen sich per exaktem Alias einer gemeinsamen
  Gegenpartei zuordnen. Originalname und Verwendungszweck bleiben erhalten.
  Bei einem fehlenden Namen bleibt die normalisierte Gegenpartei unbekannt.
- Eine Regel hat eine stabile ID, eine im Regelsatz eindeutige Priorität und
  eine Zielkategorie. Eine Liste von Suchphrasen für den Gegenparteinamen
  ist erfüllt, sobald eine der Phrasen an beliebiger Position an beiden
  Wortgrenzen vorkommt. Die Suche verwendet den normalisierten Namen nach
  der Aliasauflösung. Beispielsweise trifft `REWE` auf `MARKT REWE` und
  `REWE MARKT`, während `REWEAR` ohne Treffer bleibt. Der Verwendungszweck
  hat eine eigene Phrasenbedingung. Für bestehende Konfigurationen bleibt
  der exakte Namensvergleich verfügbar. Das Betragsvorzeichen kann eine
  Textbedingung eingrenzen.
  Alle Bedingungen einer Regel müssen erfüllt sein. Die zutreffende Regel
  mit der höchsten Priorität gewinnt. Fehlende Texte erfüllen keine
  Textbedingung. Ohne Treffer erhält die Buchung `uncategorized`.
- Startregeln verwenden gut unterscheidbare Signale, etwa einen bekannten
  Supermarktnamen. Bei Zahlungsdienstleistern wie PayPal braucht eine
  Zuordnung einen zusätzlichen Hinweis auf den konkreten Händler oder
  Zweck. Eigene Umbuchungen lassen sich aus einem positiven oder negativen
  Betrag allein nicht erkennen.

Die [synthetischen Prüffälle](starter-rules.md#synthetische-prüffälle-für-die-startkonfiguration)
zeigen Treffer, Rückfall und Vorrang für die mitgelieferte Startkonfiguration.

## Verhalten bei Änderungen

Die Administration legt Kategorien, Klassifizierungsregeln und
Gegenpartei-Aliase an, liest, ändert und entfernt sie. Eine verwendete
Kategorie kann stillgelegt werden, sobald ihre Regeln umgehängt oder
gelöscht sind. Ihre Kennung bleibt für frühere Zuordnungen lesbar.
`uncategorized` ist als Rückfallkategorie immer aktiv. Der
[HTTP-Vertrag](../../../contracts/http/classification-admin.openapi.yaml)
beschreibt die Ressourcen und Konfliktfälle.

Jede Instanz hält den vollständigen, validierten Regelstand im
Arbeitsspeicher. Bei Beginn einer Raw-Verarbeitung liest sie über das
gemeinsame Speicherinterface genau diesen lokalen Stand und verwendet ihn
bis zum Abschluss der Buchung. Diese Leseoperation löst bei beiden
Adaptern keine Datenbankabfrage aus. Ein erfolgreicher CRUD-Aufruf bestätigt
den Wechsel erst, wenn der neue Stand in der angesprochenen Instanz aktiv
ist. Nachfolgend begonnene Buchungen verwenden ihn auch innerhalb desselben
Kafka-Batches.

Der In-Memory-Adapter wird bei jedem Start aus der konfigurierten
Startdatei initialisiert. Der künftige persistente Adapter lädt den
gespeicherten aktiven Stand. Die Startdatei dient dort zur erstmaligen
Initialisierung. Laufende Instanzen müssen Änderungen aus dem gemeinsamen
Speicher zeitnah im Hintergrund übernehmen. Für den späteren
PostgreSQL-Adapter ist dafür `LISTEN`/`NOTIFY` beschlossen.
[Technischer Plan](plan.md#dauerhafte-regelstände)

Laufzeitänderungen lassen sich über die Administrationsschnittstelle
auslesen und als Startkonfiguration übernehmen.

## Kafka-Verarbeitung und Fehler

Classification verarbeitet jede gültige Raw-Lieferung mit dem bei
Verarbeitungsbeginn aktiven Regelstand. Bei einem Wiederimport oder einer
Kafka-Wiederzustellung derselben Buchung entsteht erneut ein Enriched-Event.
Die Dublettenbehandlung liegt bei
[Persistence](../../decisions/0005-deduplication-in-persistence.md).
Gezielte Änderungen am gespeicherten Bestand beschreibt
[Spec 004](../004-transaction-reclassification/spec.md).

Die Consumer-Gruppe setzt je Partition am gültigen bestätigten Offset
fort. Dieser bezeichnet den nächsten zu lesenden Record. Fehlt ein
gültiger Offset, etwa beim Erststart oder nach Ablauf der Aufbewahrung,
beginnt die Verarbeitung am ältesten Offset, den Kafka noch vorhält.

Dauerhaft ungültige Raw-Events gehen an die
[Dead-Letter Queue (DLQ)](../../../contracts/events/classification-dead-letter.md).
Dazu zählen fachlich ungültige Buchungen, etwa Legacy-Events ohne Benutzer
oder Konto, und dauerhaft unlesbare Records. Gültige Buchungen mit fehlenden
Klassifizierungshinweisen erhalten regulär `uncategorized`. Ein
DLQ-Record enthält den ursprünglichen Kafka-Eintrag, seine Position und
den Fehler. Nach bestätigter DLQ-Ablage verarbeitet der Consumer die
nachfolgenden Records weiter.

Classification bestätigt Eingangs-Offsets erst, wenn alle Records eines
gelesenen Batches entweder bestätigt als Enriched-Event oder bestätigt in
der DLQ veröffentlicht wurden. Schlägt die Verarbeitung oder der Versand
dauerhaft fehl, beendet sich die Anwendung mit Fehlerstatus. Für diesen
Batch stößt sie keine Offset-Bestätigung an. Beim Wiederanlauf können auch
bereits veröffentlichte Records aus diesem Batch erneut ausgegeben werden.
[ADR 0008](../../decisions/0008-classification-batch-failure.md)

Bei einem vorübergehenden Kafka-Ausfall bleibt die Anwendung aktiv und
versucht erneut, Kafka zu erreichen. Die Readiness meldet währenddessen
`OUT_OF_SERVICE`. Betrifft die Störung einen laufenden Batch, wird er mit
Wartezeit erneut verarbeitet. Geht die Antwort auf einen Offset-Commit
verloren, sind die tatsächlich in Kafka gespeicherten Offsets maßgeblich.
Die Liveness bleibt vom Kafka-Zustand unabhängig. Bei fatalen Fehlern
endet der Prozess auch dann mit Fehlerstatus, wenn das Abmelden des
Consumers scheitert.

## Akzeptanzkriterien

| ID | Beobachtbares Verhalten |
| --- | --- |
| CLS-01 | Bei unveränderter Klassifizierungslogik ergeben gleiche Buchungsdaten und derselbe Konfigurationsstand dieselbe Kategorie, normalisierte Gegenpartei und Regel-ID. Treffen mehrere Regeln zu, gewinnt die Regel mit der höchsten Priorität. |
| CLS-02 | Alle gemeinsamen Buchungsfelder einschließlich Benutzer, Konto und Zeilenhash bleiben unverändert, ebenso der Kafka-Key gemäß Raw-Contract. Das Ergebnis enthält den Konfigurationsstand und bei einem Regeltreffer die Regel-ID. |
| CLS-03 | Eine gültige Buchung ohne passenden Klassifizierungshinweis ergibt `uncategorized` als Enriched-Event. Ein dauerhaft ungültiger Record gelangt mit Originaleintrag, Herkunft und Fehler in die DLQ. |
| CLS-04 | Erst wenn alle Ausgaben eines Batches bestätigt sind, bestätigt Classification dessen Eingangs-Offsets. Bei einem dauerhaften Verarbeitungs- oder Versandfehler endet die Anwendung mit Fehlerstatus, ohne diesen Batch zu bestätigen. Bei erneuter Lieferung werden dessen Records erneut verarbeitet. |
| CLS-05 | Bei demselben Regelstand ergibt eine Buchung unabhängig von vorherigen oder nachfolgenden Buchungen dieselbe Anreicherung. Der Wert `isRecurring=false` bedeutet in der MVP-Ausgabe „nicht geprüft“. |
| CLS-06 | Kategorien, Regeln und Aliase sind über CRUD-Operationen verwaltbar. Jede gültige Änderung aktiviert atomar einen vollständigen Regelstand. Bei einer ungültigen oder konkurrierend überholten Änderung liefert der Speicher weiter den zuvor aktiven Stand. Ein Neustart initialisiert den In-Memory-Adapter aus der Startkonfiguration. |
| CLS-07 | Je Partition liest Classification am bestätigten Offset der Consumer-Gruppe weiter, sofern er gültig ist. Ohne gültigen bestätigten Offset beginnt die Verarbeitung beim ältesten verfügbaren Record. |
| CLS-08 | Der Dienst lädt ohne Konfigurations-Override den mitgelieferten Startkatalog einschließlich Aliasen und Regeln. Für die Beispiele des [Startkatalogs](starter-rules.md) liefert er die erwartete Kategorie und Regel-ID. |
| CLS-09 | Eine nach erfolgreichem CRUD-Aufruf begonnene Buchung verwendet auf derselben Instanz die neue Konfigurationsversion. Eine bereits begonnene Buchung verwendet für alle ihre Regeln genau den zuvor gelesenen lokalen Stand. Der Abruf über das Speicherinterface führt zu keiner Datenbankabfrage. |
| CLS-10 | Bei einem Kafka-Ausfall liefert Readiness HTTP 503 und Liveness weiterhin HTTP 200. Sobald das Eingangs-Topic wieder erreichbar und ein ausstehender Batch abgeschlossen ist, liefert Readiness wieder HTTP 200. Die Anwendung verarbeitet ohne Neustart weiter. |
| CLS-11 | Startdatei und Admin-API akzeptieren `counterpartyContainsPhrases` als Liste mit mindestens einer Suchphrase. Leere Listen und leere oder nicht textuelle Einträge werden abgelehnt. Eine passende Phrase im Gegenparteinamen genügt für diese Bedingung. Wortgrenzen verhindern Treffer auf Wortfragmente. Andere Bedingungen der Regel müssen ebenfalls zutreffen. Ältere Regeln mit `counterpartyEquals` behalten ihren exakten Vergleich. |

## Betrieb im ersten Inkrement

Die Einzelinstanz stellt die Admin-API standardmäßig lokal über Loopback
bereit. Die DLQ erbt im lokalen Compose-Stack sieben Tage Aufbewahrung.
Nach einem Prozessabbruch startet der Betreiber den Dienst mit derselben
Consumer-Gruppe neu. Korrigierte DLQ-Records kann der Betreiber manuell
erneut an das Raw-Topic senden. Zugriff, Konfiguration und Start stehen im
[Service-README](../../../services/classification-service/README.md).

Die fachliche Identität und der Raw-Key folgen den bestehenden
Buchungsverträgen. Die gezielte Neuklassifizierung gehört zu
[Spec 004](../004-transaction-reclassification/spec.md).

## Schnittstellen

Eingang ist [RawTransaction](../../../contracts/events/raw-transaction.md).
Ausgänge sind [EnrichedTransaction](../../../contracts/events/enriched-transaction.md)
und die [Classification-DLQ](../../../contracts/events/classification-dead-letter.md).
Die Verwaltung ist im [OpenAPI-Vertrag](../../../contracts/http/classification-admin.openapi.yaml)
beschrieben. Der [Plan](plan.md) hält den Konfigurationsspeicher und die
Kafka-Verarbeitung fest. Die Prüfnachweise stehen in den [Aufgaben](tasks.md).
