# Lessons Learned

Stand: 17.11.2026. Die folgenden Einträge sind Erkenntnisse aus Codeanalyse und
gezielter Reproduktion, keine behaupteten Produktionsvorfälle. Gegenmaßnahmen
sind offen, sofern nicht ausdrücklich anders angegeben.

## LL-01: Datumsparser benötigen strikte fachliche Prüfungen

- **Kontext:** Volksbank-Import, unterstützte Datumsprofile.
- **Beobachtung:** Unlesbare und vierstellige Datumswerte werden durch das
  Tagesdatum ersetzt; `31.02.26` wird auf den 28. Februar korrigiert.
- **Ursache:** Fallback auf `LocalDate.now()` und nicht strikt konfigurierte
  Datumsauflösung. Ein vorhandener Test mit vierstelligem Jahr prüft das Datum nicht.
- **Konsequenz:** Strikte Datumsvalidierung und Assertions auf fachliche Werte
  einschließlich ungültiger Kalendertage und tatsächlich unterstützter Varianten.
- **Nachweis:** [IST-01/IST-04 und Parserprobe](current-state.md).
- **Stand:** Strikte Datumsprüfung umgesetzt und ungültiges Datum im Parser und über HTTP geprüft.

## LL-02: Fehlerisolierung darf Dateifehler nicht verbergen

- **Kontext:** CSV mit fehlenden Pflichtspalten.
- **Beobachtung:** Fehler einer Zeile werden geloggt und übersprungen; eine
  unbrauchbare Datei kann null Transaktionen liefern, ohne einen Parsefehler zurückzugeben.
- **Ursache:** Breites Catch pro Record ohne strukturiertes Fehlerergebnis;
  erwartete Header werden nicht vorab validiert.
- **Konsequenz:** Header vor Zeilenverarbeitung prüfen, Zeilenfehler sammeln und
  gemäß [ADR 0003](decisions/0003-import-validation-and-acknowledgement.md)
  vor Veröffentlichung ablehnen. Informationszeilen gezielt erkennen.
- **Nachweis:** [IST-02 und Parserprobe](current-state.md).
- **Stand:** Dateiweite Ablehnung umgesetzt. Der Kafka-Test prüfte, dass die fehlerhafte Datei keine zusätzlichen Events erzeugt.

## LL-03: Formaterkennung muss auf Struktur beruhen

- **Kontext:** Mehrere Bankparser in einer Factory.
- **Beobachtung:** `DKB` im Verwendungszweck einer Volksbank-Datei kann den
  DKB-Parser auswählen, wenn er zuerst geprüft wird.
- **Ursache:** Suche nach Bankbegriffen im gesamten Dateiinhalt statt Prüfung
  des Headerprofils; erster Treffer gewinnt.
- **Konsequenz:** Parser anhand der expliziten Formatangabe auswählen und
  Pflichtspalten des gewählten Profils prüfen. Der Verwendungszweck hat
  keinen Einfluss auf die Auswahl.
- **Nachweis:** [IST-03 und Parserprobe](current-state.md).
- **Stand:** Explizite Formatwahl und Pflichtspaltenprüfung umgesetzt.

## LL-04: Unit-Tests sind kein Nachweis einer laufenden Pipeline

- **Kontext:** Factory-/Parser-Tests werden mit manueller Instanziierung ausgeführt.
- **Beobachtung:** Solche Tests prüfen weder die injizierte Factory noch
  Kafka-Bestätigungen. Vorhandene grüne Berichte sagen über diese Bereiche nichts aus.
- **Ursache:** Testumfang endet an reinen Java-Objekten.
- **Konsequenz:** Testaussagen auf den tatsächlichen Umfang begrenzen; CDI-/API-
  und Brokerprüfungen ergänzen. Asynchronen Versand am Bestätigungsergebnis messen.
- **Nachweis:** [IST-05/IST-07 und Prüfumfang](current-state.md).
- **Stand:** Quarkus- und Kafka-Verhalten im lokalen Stack geprüft. Bestätigungen und Teilfehler sind zusätzlich durch Service-Tests abgedeckt.

## LL-05: Avro-Klassen aus Contracts bei Quarkus indexieren

- **Kontext:** Upgrade auf Quarkus 4 und Avro 1.12.2.
- **Beobachtung:** Alle Unit-Tests waren grün. Beim HTTP-Import lehnte der
  Avro-Serializer die generierte Event-Klasse beim tatsächlichen Broker-Versand ab.
- **Ursache:** Die Avro-Erweiterung erkennt generierte Klassen aus dem
  Quarkus-Index. Die Klassen des separaten Contracts-Moduls fehlten dort.
- **Konsequenz:** Contracts als Index-Abhängigkeit in Quarkus konfigurieren.
  Nach Framework-Upgrades den echten Avro-Versand prüfen.
- **Nachweis:** JVM-Import mit Kafka und Schema Registry nach der
  [Konfigurationsänderung](../services/ingest-service/src/main/resources/application.properties).

## LL-06: Avro-Contract-Klassen für Classification gezielt freigeben

- **Kontext:** Classification verarbeitet generierte Avro-Records mit
  Avro 1.12.2 und dem Confluent-Serializer außerhalb von Quarkus.
- **Beobachtung:** Der Serializer verweigerte die Klassenzuordnung
  für die generierten Records aus `yafs.events`.
- **Ursache:** Die Avro-Klassenprüfung behandelte diese Klassen
  ohne explizite Freigabe als unvertrauenswürdig.
- **Konsequenz:** Die beim Dienst verwendeten Contract-Klassen einzeln
  in der Avro-Konfiguration freigeben.
- **Nachweis:** [Serialisierungs- und Batch-Tests](../services/classification-service/src/test/java/com/yafs/classification/repository/impl/ClassificationBatchListenerTest.java).

## LL-07: Beim Stoppen auf das Schließen des Kafka-Consumers warten

- **Kontext:** Lokaler Neustart des paketierten Classification-Dienstes.
- **Beobachtung:** Nach SIGTERM wartete die Consumer-Gruppe 45 Sekunden
  auf das Timeout des vorherigen Members, bevor der neue Dienst weiterlas.
- **Ursache:** Der JVM-Shutdown konnte beendet sein, bevor die
  Kafka-Verarbeitung ihre Clients geschlossen hatte.
- **Konsequenz:** Spring Kafka verwaltet den Consumer-Lifecycle. Beim
  Schließen des Kontexts wartet der Listener-Container begrenzt auf das
  Ende der Verarbeitung und das Schließen des Consumers. Beim Warten
  auf einen Producer-Ack kann ein Interrupt auch das Abmelden des
  Consumers abbrechen. Der Error Handler löst einen fatalen Shutdown
  daher direkt und mit einer Frist aus.
- **Nachweis:** Wiederanlauf im [Broker-Test](specs/002-rule-based-classification/tasks.md)
  und [Prozess-Test mit unterbrochenem Versand](../services/classification-service/src/test/java/com/yafs/classification/config/KafkaFatalShutdownTest.java).

## LL-08: Boot-BOM mit Avro- und Testcontainer-Abhängigkeiten abgleichen

- **Kontext:** Der Persistence-Kafka-Test kopiert beim Containerstart ein
  Startskript in den Broker-Container.
- **Beobachtung:** Testcontainers brach mit `NoSuchMethodError` ab, bevor
  der Broker-Test ausgeführt wurde.
- **Ursache:** Avro 1.12.2 brachte Commons Compress 1.28.0 mit. Der Boot-BOM
  wählte Commons Lang 3.13.0, in dem eine vom Archiv-Code aufgerufene
  Methode fehlte.
- **Konsequenz:** Im Persistence-Modul die von Avro verwendete Commons-Lang-
  Version abgleichen und nach Versionsänderungen den Broker-Test ausführen.
- **Nachweis:** [Persistence-POM](../services/persistence-service/pom.xml) und
  erfolgreicher [Kafka-Wiederanlauftest](../services/persistence-service/src/test/java/com/yafs/persistence/repository/impl/PersistenceKafkaRecoveryTest.java).

## LL-09: Buchungstage ohne java.sql.Date übertragen

- **Kontext:** Persistence speichert Buchungstage als PostgreSQL-`DATE` und
  verarbeitet sie in Java als `LocalDate`.
- **Beobachtung:** PostgreSQL speicherte das Schaltjahrdatum `0000-02-29`.
  Beim Lesen durch Hibernate scheiterte die Umwandlung in `LocalDate`.
- **Ursache:** Hibernates Standardabbildung für `DATE` verwendete
  `java.sql.Date.toLocalDate()`. Der interne Zwischenwert interpretierte
  das Jahr `0000` als Jahr `0001`.
- **Konsequenz:** Im PostgreSQL-Adapter den proleptischen Buchungstag als
  Tagesabstand zur Unix-Epoche an JDBC übergeben und auslesen. Das fachliche
  Modell verwendet `LocalDate`, die Spalte bleibt vom Typ `DATE`.
- **Nachweis:** [PostgreSQL-Integrationstest](../services/persistence-service/src/test/java/com/yafs/persistence/repository/impl/PostgresBookingRepositoryTest.java)
  für `0000-02-29` und `1582-10-05` sowie den historischen Datumsfilter.

## LL-10: Bankprofile mit eindeutig zugeordneten Exporten prüfen

- **Kontext:** Frische DKB- und Volksbank-Exporte gegen den CSV-Import geprüft.
- **Beobachtung:** Beide CSV-Header passten vollständig zum Profil der jeweils
  anderen Bank. Der DKB-Vorspann enthielt außerdem eine Zeitraumzeile und ein
  quotiertes Leerfeld.
- **Ursache:** Die Zuordnung der Header zu den Banken war seit dem ersten
  Commit vertauscht. Synthetische Tests übernahmen sie und ließen die beiden
  Vorspannzeilen aus.
- **Konsequenz:** Profilzuordnung mit Exporten bekannter Herkunft prüfen und
  deren Struktur in synthetischen Tests nachbilden. Pro Format den richtigen
  und den falschen Bankheader abdecken.
- **Nachweis:** [Servicetests](../services/ingest-service/src/test/java/com/yafs/ingest/domain/service/IngestionServiceTest.java)
  und [Profilkorrektur](specs/001-csv-import/tasks.md#profilkorrektur-am-07122026).

## LL-11 · PostgreSQL-Summen am Rand des Zahlenbereichs prüfen

Zwei einzeln speicherbare Beträge mit je 131.072 Vorkommastellen ergaben in
PostgreSQL bei `SUM(numeric)` den Fehler `22003`. Auch bei gültigen
Gruppensummen kann allein die Gesamtsumme den Zahlenbereich überschreiten.
Persistence liest in diesem Fehlerfall die gefilterten Beträge und ihre
Gruppenschlüssel in einer Abfrage und addiert sie mit `BigDecimal`.
Der [PostgreSQL-Integrationstest](../services/persistence-service/src/test/java/com/yafs/persistence/repository/impl/PostgresTransactionRepositoryTest.java)
prüft beide Fälle einschließlich Gruppenreihenfolge und Paginierung.

Neue Einträge enthalten Kontext, Beobachtung, nachgewiesene Ursache,
konkrete Gegenmaßnahme und einen Nachweis. Nach einer Korrektur Test/Änderung
verlinken und den Stand aktualisieren. Reine Vermutungen ins Fragenregister
oder in die Bestandsaufnahme aufnehmen, nicht als bewiesene Lektion ausgeben.
