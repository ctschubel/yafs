# Aufgaben für Spec 002

Status – Erstes Inkrement umgesetzt und geprüft. Akzeptanzkriterien stehen
in der [Spec](spec.md), technische Details im [Plan](plan.md).

- [x] Das erste Inkrement des [Startkatalogs](starter-rules.md) mit 17 Regeln
  bestätigen. Q-07, CLS-08.
- [x] CRUD-Umfang, Fehlerabbruch pro Batch und Inhalt der DLQ-Nachricht
  festlegen. Q-10, Q-12, CLS-03, CLS-04, CLS-06.
- [x] Klassifizierungslogik und beschriftete Beispiele umsetzen. Vorrang,
  Normalisierung und Aliase, den Zweck als alleiniges Signal, die
  Betragsrichtung, Wortgrenzen, fehlende Hinweise und konkurrierende
  Treffer prüfen. Dieselbe Buchung isoliert und in unterschiedlicher
  Reihenfolge mit anderen Buchungen prüfen. CLS-01, CLS-03, CLS-05.
- [x] Lokalen [Admin-Zugriff](spec.md#betrieb-im-ersten-inkrement)
  festlegen und Q-12 im [Fragenregister](../../open-questions.md) nachziehen.
  CLS-06, CLS-09.
- [x] Enriched-Contract und [CRUD-Vertrag](../../../contracts/http/classification-admin.openapi.yaml)
  finalisieren. Fallback, Regel-ID und Konfigurationsversion,
  Wiederkehrstatus, Payload-Beispiele und Schutz der Admin-Endpunkte prüfen.
  Bestehende Event-Beispiele auf Lesbarkeit mit dem neuen Reader prüfen.
  CLS-02, CLS-03, CLS-05, CLS-06.
- [x] Den [DLQ-Vertrag](../../../contracts/events/classification-dead-letter.md)
  abschließen. Topic, Wire-Format und Fehlergründe festlegen. Aufbewahrung,
  Zugriff und Wiederverarbeitung aus Q-10 vor Kafka-Integration klären.
  Retry-Grenzen, Versand-Timeouts und den betrieblichen Wiederanlauf
  ausarbeiten. CLS-03, CLS-04.
- [x] Konfigurationsspeicher und CRUD-Adapter umsetzen. Default und
  Startdatei, Startfehler, CRUD je Ressource, eine verwendete Kategorie bei
  der Stilllegung und zwei parallele Schreibversuche mit demselben
  Ausgangsstand prüfen. Nach einem Neustart der In-Memory-Instanz ist
  die Startkonfiguration aktiv. CLS-06, CLS-09.
- [x] Den [Startkatalog](starter-rules.md) als mitgelieferte Konfiguration
  abbilden. Die Beispiele über den normalen Ladepfad mit der tatsächlich
  mitgelieferten Datei prüfen. CLS-08.
- [x] Spring-Boot-Anwendung und Kafka-Verarbeitung integrieren. Raw-Felder
  und Schlüssel unverändert durchreichen. Erststart mit vorhandenen
  Raw-Events, Neustart derselben Gruppe mit gültigen Offsets und Neustart
  mit einem durch Aufbewahrung ungültig gewordenen Offset prüfen.
  Versandbestätigung, Retry und erneute Klassifizierung bei
  Wiederzustellung prüfen. Ein dauerhaft unlesbares Event und ein altes
  Event ohne Benutzer- oder Kontokontext müssen mit Originaleintrag und
  Fehler in der DLQ ankommen. Nach bestätigter DLQ-Ablage die nächste
  gültige Buchung verarbeiten. In einem Batch erst den Versand mehrerer
  Records bestätigen, dann den Enriched- oder DLQ-Versand fehlschlagen
  lassen. Prozessstatus, die offenen Batch-Offsets und die erneute
  Verarbeitung nach Neustart prüfen.
  CLS-02 bis CLS-05, CLS-07.
- [x] Modul- und Paketierungsprüfung ausführen. Die paketierte Anwendung
  gegen Kafka und Schema Registry starten. Einen synthetischen DKB- und
  Volksbank-Import verarbeiten, die Enriched-Events zurücklesen und die
  Wirkung einer Admin-Änderung zwischen zwei Buchungen desselben
  Kafka-Batches nachweisen. Prüfen, dass der Lesezugriff über das gemeinsame
  Speicherinterface aus dem lokalen Stand bedient wird.
  Gemessene Klassifizierungsqualität und Prüfergebnisse dokumentieren.
  CLS-01 bis CLS-09.

## Prüfnachweise vom 04.12.2026

- `mvn -pl services/classification-service -am package` war erfolgreich.
  Die 69 Classification-Tests prüfen die Klassifizierung, Startdatei,
  Versionskonflikte, HTTP-CRUD, Batch-Commits, Regelwechsel innerhalb
  eines Batches, Legacy-Avro, Retry und DLQ.
- `mvn test` war im vollständigen Reactor erfolgreich. Es liefen
  69 Classification- und 26 Ingestion-Tests. Der Build lief mit JDK 27
  und den Compilerzielen aus den POMs.
- Die lokale Schema Registry akzeptierte das neue Enriched-Schema
  als rückwärtskompatibel zum vorherigen Writer-Schema.
- Im lokalen Kafka-Stack verarbeitete das paketierte Classification-JAR
  unter Java 17 synthetische DKB- und Volksbank-Importe aus dem
  Ingest-Binary. Kafka
  lieferte `groceries` und `salary` mit Regel-ID und Konfigurationsversion.
  Ein CRUD-Regelwechsel wurde ohne Neustart am nächsten Enriched-Record
  sichtbar. Ein Neustart setzte am bestätigten Offset fort und lud den
  Startstand. Nach simuliertem Ablauf älterer Records begann der
  Consumer am ältesten noch verfügbaren Record.
- Die DLQ erhielt einen unlesbaren Record einschließlich Key, Payload
  und doppelter Header sowie einen Record ohne Buchungskontext. Bei
  absichtlich abgelehntem DLQ-Versand nach bereits bestätigter Ausgabe
  endete der Prozess mit Fehlerstatus. Der Batch blieb unbestätigt.
  Nach dem Neustart wurde die Ausgabe wiederholt, die DLQ bestätigt und
  der Batch-Offset fortgeschrieben.
- In zwölf zusätzlichen synthetischen Fällen waren alle sieben
  automatisch zugeordneten Buchungen korrekt. Fünf blieben
  `uncategorized` (41,7 %). Die Stichprobe belegt keine Abdeckung
  für reale Bankexporte.

## Strukturrefactoring vom 04.12.2026

Nach der Paketumstellung und der Aufteilung von Kafka-Konfiguration,
Handler, Consumer und Producer waren `clean package` für das Modul,
alle 95 Reactor-Tests und der Kafka-Test mit dem paketierten Dienst
unter Java 17 erfolgreich. Der Brokertest umfasste beide Importprofile,
einen Regelwechsel, Neustart, Offset-Reset und einen fehlgeschlagenen
DLQ-Versand mit anschließender Wiederverarbeitung.

## Klassifizierung vom Kafka-Ablauf getrennt

Nach dem Verschieben von Subscription, Polling und Offset-Commit in den
Kafka-Adapter bestanden das saubere Modul-Paket und alle 96 Reactor-Tests.
Der neue Regressionstest prüft die Commit-Grenze für mehrere Partitionen.
Der Brokertest mit dem paketierten Dienst unter Java 17 bestätigte erneut
beide Importprofile, Regelwechsel, Neustart, Offset-Reset sowie den
unbestätigten Batch bei fehlgeschlagenem DLQ-Versand.

## Spring-Lifecycle für den Kafka-Consumer

Zwei zusätzliche Spring-Kontext-Tests prüfen den automatischen Start
auf einem eigenen Thread, das Warten beim Shutdown und das Schließen
des Kontexts nach einem fatalen Worker-Fehler. Modul-Paketierung und
alle 98 Reactor-Tests waren erfolgreich. Im lokalen Kafka-Stack lief
das Paket unter Java 17. Ein erzwungener DLQ-Versandfehler beendete
den Prozess mit Status 1, und der Neustart verarbeitete den offenen
Batch erneut.

## Spring Kafka Batch Listener

- [x] Polling, Rebalancing und Offset-Commit an den Spring Kafka
  Listener-Container übergeben. Die fachliche Klassifizierung erhält
  pro Aufruf eine Buchung und den lokalen Regelstand. CLS-02, CLS-04, CLS-07.
- [x] Mit einem eingebetteten Broker prüfen, dass ein Batch vor Abschluss
  des DLQ-Versands offen bleibt und bei einem Fehler im Folgebatch der
  zuvor bestätigte Offset bestehen bleibt. CLS-03, CLS-04.
- [x] Das Classification-JAR mit `mvn -o -pl services/classification-service
  -am clean package` bauen und mit `mvn -o test` den Reactor prüfen.
  69 Classification- und 26 Ingestion-Tests liefen erfolgreich.
- [x] Das JAR unter Java 17 im lokalen Kafka- und Schema-Registry-Stack
  prüfen. Synthetische DKB- und Volksbank-Importe, DLQ, Regelwechsel,
  Neustart am bestätigten Offset und Offset-Reset nach Ablauf älterer
  Records waren erfolgreich. Ein abgelehnter DLQ-Versand nach bereits
  bestätigter Enriched-Ausgabe ließ den Batch unbestätigt und beendete
  die Anwendung mit Status 1. Nach dem Neustart veröffentlichte sie die
  Ausgabe erneut, bestätigte die DLQ-Ausgabe und schrieb den Offset fort.
  CLS-02, CLS-03, CLS-04, CLS-07, CLS-09.

## Readiness und Fehlerbehandlung bei Kafka-Ausfällen

- [x] Mit einem eingebetteten Broker prüfen, dass ein Batch bei
  ausstehender Producer-Bestätigung offen bleibt. Einen wiederholbaren
  Versandfehler auslösen und beim zweiten Versuch Readiness, DLQ,
  Mehrfachausgabe und Offset-Fortschreibung prüfen. CLS-04, CLS-10.
- [x] In einer separaten JVM das Warten auf die Producer-Bestätigung
  unterbrechen. Prozessstatus 1 und ausbleibenden Offset-Commit trotz
  fehlgeschlagener Consumer-Abmeldung prüfen. CLS-04.
- [x] `mvn -o -pl services/classification-service -am clean package` und
  `mvn -o test` ausführen. Die 70 Classification- und 26 Ingestion-Tests
  waren erfolgreich.
- [x] Das JAR unter Java 17 ohne Kafka starten. Readiness lieferte HTTP
  503 und Liveness HTTP 200. Sobald der Broker und das Eingangs-Topic
  erreichbar waren, lieferte derselbe Prozess Readiness HTTP 200.
  Anschließend wurde ein DLQ-Versand durch zu wenige Replikate blockiert
  und der Broker während der Batch-Wiederholung gestoppt. Vor der
  Erholung blieb der Batch unbestätigt. Nach dem Wiederanlauf des Brokers
  und Freigabe des DLQ-Versands bestätigte derselbe
  Classification-Prozess Offset 2 und meldete wieder Readiness HTTP 200.
  CLS-03, CLS-04, CLS-10.
- [x] Die End-to-End-Fälle mit synthetischen DKB- und Volksbank-Importen,
  Regelwechsel, Offset-Reset und dauerhaft abgelehntem DLQ-Versand
  erneut ausführen. Beim dauerhaften Fehler endete das JAR mit Status 1,
  der Batch blieb offen und wurde nach dem Neustart erneut verarbeitet.
  CLS-03, CLS-04, CLS-07, CLS-09.

## Suchphrasen für Gegenparteien

- [x] Die Phrasenliste in Startdatei, Regelmodell und CRUD-API aufnehmen.
  HTTP-Vertrag und generiertes OpenAPI-Schema abgleichen. CLS-06, CLS-11.
- [x] Vorbereitete Wortgrenzen-Suche nutzen und den Startkatalog auf
  Händlerphrasen umstellen. Regel-IDs und Prioritäten beibehalten.
  CLS-01, CLS-08, CLS-11.
- [x] Wortgrenzen, mehrere Alternativen, Regelpriorität, Fehlerfälle und
  Kompatibilität der bestehenden exakten Regeln prüfen. CLS-01, CLS-06, CLS-11.
- [x] Classification paketieren und den Maven-Reactor testen. 94
  Classification- und 26 Ingestion-Tests liefen erfolgreich.

## Erweiterung des Startkatalogs um Händler

- [x] Die DKB-Kurzform `Aldi` zuordnen und mit synthetischen Fällen gegen
  `ALDI TALK` abgrenzen. CLS-08.
- [x] Weitere Supermärkte sowie Baumärkte und Tankstellen im Startkatalog
  ergänzen und mit synthetischen Händlerbuchungen prüfen. CLS-08.
- [x] Acht synthetische DKB-Buchungen parsen und klassifizieren.
  107 Classification- und 30 Ingestion-Tests ausführen und das
  Classification-JAR paketieren. CLS-08.

## Weitere Händler und Mietzahlungen

- [x] Den Startkatalog um Drogerieeinkäufe sowie weitere Händler und
  Schreibweisen für Lebensmittel, Tanken, Baumärkte, Bäckereien und
  Versicherungen ergänzen. CLS-08.
- [x] Mietzahlungen über eine nachrangige Zweckregel einordnen und die
  Abgrenzung zur Transportermiete sowie das Betragsvorzeichen prüfen.
  CLS-01, CLS-08.
- [x] Classification paketieren und 126 Tests ausführen. Die neuen
  Katalogfälle werden mit synthetischen Buchungen geprüft. CLS-08.

## Stromzahlungen als Wohnkosten

- [x] Stromzahlungen an Naturwerke und E.ON über Gegenpartei und
  Verwendungszweck `housing` zuordnen und `Abschlag Strom` sowie
  `Abschlag 09 Strom` synthetisch prüfen. CLS-08.
- [x] Classification paketieren und 130 Tests ausführen. CLS-08.
