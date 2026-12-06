# Technischer Plan für Spec 002

Status – Umsetzungsplan zu [Spec 002](spec.md).

## Klassifizierungslogik

Eine Java-Implementierung nimmt die Daten einer einzelnen Buchung und einen
unveränderlichen Konfigurationsstand entgegen. Sie liefert Kategorie-ID,
normalisierte Gegenpartei und die optionale Regel-ID. Der Kafka-Adapter
übernimmt die gemeinsamen Felder aus Raw und ergänzt das Ergebnis.
Der Anwendungscode liest den vorbereiteten lokalen Regelstand und
aktiviert neue Stände über dasselbe Speicherinterface. Der jeweilige
Adapter verwaltet seine lokale Referenz.

1. Eingabetexte und Regelwerte für Vergleiche gleich behandeln. Unicode per
   NFKC vereinheitlichen, ohne Sprachraumabhängigkeit kleinschreiben und
   Leerraum vereinheitlichen. Wortfolgen an Wortgrenzen prüfen. Akzente und
   Ziffern erhalten. Leere Texte sind fehlende Hinweise.
2. Den Vergleichswert des Namens per exaktem Alias auf den konfigurierten
   Gegenparteinamen abbilden. Regeln für die Gegenpartei vergleichen mit der
   vereinheitlichten Form dieses Namens. Für die Ausgabe den konfigurierten
   Namen bzw. bei unbekanntem Alias den vereinheitlichten Namen verwenden.
   Bei einem direkt gelieferten kanonischen Namen dieselbe konfigurierte
   Schreibweise ausgeben wie bei zugehörigen Aliasen. Gibt es mehrere
   gleichwertige konfigurierte Zielschreibweisen, lexikografisch die
   kleinste verwenden. Explizite Aliase haben Vorrang und werden einmal
   angewendet.
3. Die beim Laden nach Priorität sortierten Regeln prüfen. Die Händlerliste
   trifft, wenn ein Suchbegriff im Gegenparteinamen an beiden Wortgrenzen
   vorkommt. Den gleichen Vergleich für die einzelne Zweckphrase nutzen.
   Ein exakter Name bleibt als Bedingung für bestehende Regeln verfügbar.
   Ein Vorzeichenfilter kann mit mindestens einer Textbedingung kombiniert
   werden. Phrasen beim Aktivieren normalisieren, als literale Suchmuster
   vorbereiten und zusammen mit dem Regelstand austauschen. Pro Event
   reicht ein Durchlauf bis zum ersten Treffer.

Zur Beurteilung der Qualität einen beschrifteten synthetischen oder
anonymisierten Beispielsatz anlegen. Fälle aus beiden Bankprofilen,
Namensvarianten, Zahlungsdienstleister, Rückerstattungen und fehlende
Hinweise abdecken. Einen Teil der Beispiele für die Beurteilung
zurückhalten, während die Startregeln erstellt werden. Den Anteil korrekter
Zuordnungen unter den zugeordneten Buchungen und den Anteil
`uncategorized` über alle Buchungen messen. Erwartete Rückfälle bei
mehrdeutigen Eingaben als eigene Prüffälle festhalten.

## Konfiguration und Administration

- JSON-Dokument mit Katalog, Aliaszuordnungen und Regeln. Die mitgelieferte
  Startkonfiguration bildet den [Startkatalog und die Startregeln](starter-rules.md)
  ab. Optional zeigt `YAFS_CLASSIFICATION_CONFIG_FILE` auf eine
  andere Startdatei. Der In-Memory-Adapter wird bei jedem Start daraus
  initialisiert. Eine dafür benötigte ungültige oder nicht lesbare Datei
  führt zu einem Startfehler.
- `yafs.classification.store` wählt den Speicheradapter. Fehlt die
  Property oder steht sie auf `memory`, registriert Spring den
  In-Memory-Store. Für einen anders ausgewählten
  Adapter lässt Spring diese Bean-Methode samt Laden der Startdatei aus.
  Der Regelcompiler steht jedem Adapter zur Verfügung.
- Das gemeinsame Speicherinterface bietet zwei Operationen. Die erste
  liefert den aktiven vorbereiteten Stand aus der lokalen Referenz, die
  zweite ersetzt ihn atomar, wenn der erwartete Stand noch aktiv ist.
  Der In-Memory-Adapter wechselt seine Referenz per Compare-and-set.
  Ein späterer PostgreSQL-Adapter prüft die erwartete Version am
  persistenten Stand und speichert bedingt in einer Transaktion. Nach
  erfolgreichem Commit übernimmt er den neuen Stand lokal. Ein CRUD-Erfolg
  folgt bei beiden Adaptern erst nach der lokalen Aktivierung.
- Vor Aktivierung insbesondere Pflichtfelder, eindeutige IDs und
  Prioritäten, eindeutige normalisierte Aliase, nicht leere Bedingungen und
  aktive Zielkategorien validieren. Die IDs des aktuellen Katalogs bleiben
  bei einem Austausch erhalten. Zum Entfernen aus der aktiven Auswahl wird
  eine Kategorie stillgelegt. Ältere Ausgaben können ihre Kategorie-ID
  weiter als Gruppierungsschlüssel verwenden. Bei In-Memory-Betrieb kann
  die Zuordnung zum Anzeigenamen nach einem Neustart fehlen, wenn ein
  benutzerdefinierter Katalog nicht in die Startdatei übernommen wurde.
- Der [OpenAPI-Entwurf](../../../contracts/http/classification-admin.openapi.yaml)
  beschreibt CRUD für Kategorien, Regeln und Aliase sowie einen Lesezugriff
  für den vollständigen exportierbaren Regelstand. Pro Änderung eine
  Kopie des aktiven Stands bearbeiten, gemeinsam validieren und bedingt
  aktivieren. Noch verwendete Kategorien verursachen bei einer
  Stilllegung einen Konflikt. Die bisherige Kategorie-ID bleibt im
  Katalog lesbar. Regeln und Aliase können entfernt werden.
- Der Stand erhält einen SHA-256-Fingerabdruck über eine festgelegte
  kanonische JSON-Darstellung, die auch der Export ausgibt. Der
  Fingerabdruck dient als gemeinsames `ETag` des Regelstands auf den
  Ressourcen und als Konfigurationsversion im Event. Jeder Schreibzugriff
  prüft den konkreten erwarteten Stand mit `If-Match`. Der Fingerabdruck
  identifiziert Konfigurationsinhalte über Neustarts hinweg.
  Historische Konfigurationen sind nur rekonstruierbar, wenn deren
  Dokumente aufbewahrt wurden. Die Version der Klassifizierungslogik
  folgt dem jeweiligen Anwendungsrelease.
- Jede CRUD-Änderung ist einzeln sichtbar. Eine neue Regel lässt sich
  durch die Abstände im Startregelsatz zwischen vorhandene Prioritäten
  einfügen. Beim Umbenennen eines kanonischen Gegenparteinamens müssen
  auch Regeln geprüft werden, die den bisherigen Namen vergleichen.
  Der gemeinsame Versionsvergleich kann auch parallele Änderungen an
  verschiedenen Ressourcen in einen Konflikt führen. Ein erneutes Lesen
  des Regelstands zeigt dem Administrator die Änderungen vor dem
  nächsten Schreibversuch.
- Laufzeitadministration mit In-Memory-Speicher ist für eine Einzelinstanz
  vorgesehen. Die Administrationsschnittstelle ist nur im lokalen
  bzw. abgesicherten administrativen Zugriff erreichbar. Der Import-Header
  `X-User-Id` dient der fachlichen Benutzerzuordnung. Gemeinsame Änderungen
  mehrerer Instanzen benötigen einen gemeinsamen Speicher samt
  festgelegter Sichtbarkeit. Vor der HTTP-Implementierung den konkreten
  Schutz des Endpunkts im OpenAPI-Entwurf und im Betriebskonzept festhalten.

### Dauerhafte Regelstände

Als späteren Ausbau einen PostgreSQL-Adapter für den Konfigurationsspeicher
vorsehen. Die Daten gehören zu Classification: Kategorien, Aliaszuordnungen
und Regeln. Die Buchungen gehören zur
[Persistence nach Spec 003](../003-transaction-persistence/spec.md).

Vorgeschlagen ist, vollständige Konfigurationsdokumente unveränderlich unter
ihrem Fingerabdruck abzulegen und den aktiven Stand über eine Referenz
auszuwählen. Das Speichern des neuen Dokuments und der bedingte Wechsel
des aktiven Stands erfolgen in derselben Datenbanktransaktion. Beim ersten
Start mit leerem Speicher initialisiert die Startdatei den fehlenden
aktiven Stand. Sobald ein aktiver Stand gespeichert ist, lädt der Adapter
ihn bei jedem weiteren Start aus PostgreSQL. Für die
[Neuklassifizierung nach Spec 004](../004-transaction-reclassification/spec.md)
muss zusätzlich ein bestimmter Regelstand über seine Version lesbar bleiben,
solange ein Lauf darauf angewiesen ist.

Für den späteren PostgreSQL-Adapter ist `LISTEN`/`NOTIFY` beschlossen.
Beim Speichern sendet der Adapter in derselben Transaktion ein `NOTIFY`
als Signal, den aktiven Regelstand zu laden. PostgreSQL liefert das Signal
nach dem Commit. Die Instanzen warten über eine eigene Listener-Verbindung
auf Benachrichtigungen.
[PostgreSQL-Dokumentation zu NOTIFY](https://www.postgresql.org/docs/15/sql-notify.html)

Beim Start und nach einer Wiederverbindung zuerst `LISTEN` registrieren
und bestätigen, dann den gültigen aktiven Stand laden. Vor dem Einlesen
aus Kafka den Startstand lokal vorbereiten. Nach einem Signal den aktuellen
Stand laden, validieren und die Referenz atomar austauschen. Lokale
Admin-Aktivierung und Hintergrundaktualisierung so koordinieren, dass
eine verzögerte Aktualisierung keinen inzwischen aktivierten Stand
überschreibt.
[PostgreSQL-Dokumentation zu LISTEN](https://www.postgresql.org/docs/15/sql-listen.html)

Im Normalbetrieb lösen Start, Wiederverbindung und eine Änderung den
Lesezugriff auf PostgreSQL aus. Während des Betriebs soll ein
fehlgeschlagener Aktualisierungsversuch den zuletzt validierten Stand
aktiv lassen und als Störung sichtbar sein. Den erneuten Abgleich mit
Wartezeit versuchen. Aufbewahrung und Verhalten bei längerem Ausfall vor
Einführung des Adapters festlegen.

Mit zwei Instanzen die Übernahmedauer messen und nachweisen, dass ohne
Regeländerung auch bei steigender Raw-Rate keine SQL-Leseabfragen für den
Regelstand entstehen. Bei getrennter Listener-Verbindung eine Änderung
speichern und prüfen, dass der Adapter nach Wiederverbindung den dann
gültigen Stand lädt. Den Neustart mit abweichender Startdatei ebenfalls
prüfen.

## Kafka und Verträge

- Die Spring-Boot-Anwendung verdrahtet in `config.KafkaConfiguration` den
  Spring Kafka Batch Listener mit Producer, Avro-Codec und
  `domain.TransactionClassifier`. Der Kafka-Adapter in `repository.impl`
  kennt Topics, Kafka-Records und Versandbestätigungen. Der Klassifizierer
  verarbeitet Buchungen mit dem bei Verarbeitungsbeginn gelesenen Regelstand.
  Mit Avro und
  Schema Registry vom bestehenden Topic `raw-transactions` lesen und
  auf das vorgesehene Topic `enriched-transactions` schreiben. Den
  bestehenden Schlüsselvertrag einhalten. Consumer, Producer und
  HTTP-Vertrag auf dem normalen Startpfad des paketierten Dienstes prüfen.
- Spring verwaltet Subscription, Polling, Rebalancing und Shutdown
  über den Container des `@KafkaListener`.
- Das Enriched-Schema um `classificationConfigVersion` und
  `classificationRuleId` ergänzen. Beide sind aus Legacy-Events als
  `null` lesbar, indem sie im Avro-Schema einen Nullable-Typ mit
  Default `null` erhalten. Der neue Producer liefert die Version
  immer. Die Regel-ID ist beim Fallback `null`. `category` enthält die
  stabile Kategorie-ID. Für den bestehenden Pflichtstring
  `merchantNormalized` bedeutet der leere Wert „Gegenpartei unbekannt“.
  Der normalisierte Name dient der Gruppierung. Der Buchungsschlüssel
  folgt weiterhin dem bestehenden Event-Vertrag.
- `isRecurring` für neue MVP-Ausgaben dokumentiert auf `false` setzen.
  Vor einer späteren Wiederkehrerkennung einen expliziten Status für
  „unbekannt“, „wiederkehrend“ und „nicht wiederkehrend“ vereinbaren.
- Kafka Auto-Commit und Commits bei Partitionszuweisung deaktivieren.
  Der Listener bestätigt bei `AckMode.MANUAL_IMMEDIATE` den gesamten
  Batch genau einmal am Ende, nachdem Kafka alle Enriched- und DLQ-Ausgaben
  bestätigt hat. So läuft ein synchroner Commit-Fehler über denselben
  Batch-Fehlerpfad wie ein Versandfehler. Bei einem dauerhaften
  Verarbeitungs- oder Versandfehler den Dienst mit Fehlerstatus beenden
  und für diesen Batch keinen Commit anstoßen.
  Eine feste Consumer-Gruppen-ID verwenden, damit Neustarts die
  gespeicherten Offsets je Partition wiederverwenden. Bei fehlendem
  oder ungültigem Offset die Partition ab ihrem ältesten verfügbaren
  Offset lesen.
  Ein Absturz zwischen Versand und Offset-Bestätigung kann zu einer
  wiederholten Ausgabe führen. Der Consumer verarbeitet jede Raw-Lieferung.
  Persistence behandelt erneute Enriched-Lieferungen nach dem
  Buchungsschlüssel. Geht die Antwort auf einen bereits angestoßenen Commit
  verloren, sind beim Wiederanlauf die tatsächlich in Kafka gespeicherten
  Offsets maßgeblich.
- Dauerhaft ungültige Eingaben mit Fehlergrund und Herkunft an die
  [Classification-DLQ](../../../contracts/events/classification-dead-letter.md)
  senden. Der Kafka-Adapter muss auch Deserialisierungsfehler erfassen
  können und verfügbare Ursprungsdaten für die DLQ erhalten.
- Vorübergehende Fehler bei Schema Registry und Producer-Metadaten
  bis zu dreimal versuchen, mit Wartezeiten von 250 ms und 500 ms.
  Der Kafka-Client verwaltet Wiederverbindungen des Consumers. Der Spring
  Kafka Error Handler wiederholt bei vorübergehenden Kafka-Fehlern den
  gesamten Batch mit Backoff. Der Kafka-Producer führt bis zu zwei
  Wiederholungen innerhalb eines Versand-Timeouts von acht Sekunden aus.
  Ein fataler Verarbeitungsfehler löst den Prozessabbruch direkt im
  Error Handler aus. Die Anwendung wartet begrenzt auf den Stopp des
  Consumers und endet mit Status 1.
  Den lokalen Dienst mit derselben Consumer-Gruppe erneut starten.
- Ein Kafka-Health-Indicator prüft das Eingangs-Topic mit kurzem Timeout
  im Hintergrund. Actuator verwendet den letzten Status zusammen mit dem
  Zustand der Batch-Verarbeitung für Readiness. Liveness prüft den
  Anwendungszustand unabhängig vom Broker.

## Vertrags- und Designabgleich vor der Umsetzung

Der [OpenAPI-Vertrag](../../../contracts/http/classification-admin.openapi.yaml)
beschreibt die lokale Administration. Avro-Struktur, Fehlercodes und
Aufbewahrung stehen im [DLQ-Vertrag](../../../contracts/events/classification-dead-letter.md).
Die [Aufgaben](tasks.md) führen die Prüfungen auf.
