# Aufgaben: CSV-Import

Stand 19.11.2026. Reihenfolge und Abhängigkeiten ergeben sich aus dem
[Plan](plan.md). Abgehakte Dokumentationsarbeit bedeutet keinen implementierten
Importvertrag. Technisch abhängige Aufgaben bleiben bis zur Entscheidung offen.

## SDD-Aufnahme

- [x] SDD-01: Quellen, vorhandene Tests und Konfiguration erfassen; Iststand und Zielbild trennen.
- [x] SDD-02: Validierungs-, Konto-, Dubletten- und Erfolgsgarantien mit dem Nutzer klären; ADRs und Spec anlegen.
- [x] SDD-03: Bestehende Contracts mit ihrem tatsächlichen Status dokumentieren; offene Detailentscheidungen bündeln.
- [x] SDD-04: Parserbefunde direkt reproduzieren; begrenzten Prüfumfang und Maven-Umgebungsfehler festhalten.

## Reproduzierbare Basis — IMP-09

- [x] IMP-T01: Frischen Maven-Testlauf nach Auflösung fehlender Build-Abhängigkeiten herstellen; Pluginversionen prüfen.
- [x] IMP-T02: CDI-Registrierung und tatsächliche Injektion von Factory/Parsern implementieren und per Framework-Test prüfen.
- [x] IMP-T03: Lokale Ports, Kafka-Listener, Registry und Avro-Serializer abgleichen; Start-/Build-Nachweis erheben.

## Profil und dateiweite Validierung — IMP-02 bis IMP-05

- [x] IMP-T04: Q-03/Q-06 für die unterstützten Exportprofile lösen; erwartete Header, Kalenderdaten, Informationszeilen und EUR-Verhalten festhalten.
- [x] IMP-T05: Pflichtformat und Pflichtspaltenprüfung umsetzen. Fehlende, unbekannte und unpassende Formatangaben sowie Bankbegriffe im Beschreibungstext testen. Abhängig von T04.
- [x] IMP-T06: Strikte Datums-/Betragsvalidierung und strukturierten Zeilenfehler implementieren. Abhängig von T04.
- [x] IMP-T07: Informationszeilen gezielt erkennen; pauschales Überspringen leerer Beträge ablösen. Abhängig von T04.
- [x] IMP-T08: Alle Zeilen vor Versand validieren; bei Fehler null Sends nachweisen. Abhängig von T05 bis T07.

## Benutzer- und Buchungsidentität — IMP-01, IMP-07, IMP-08

- [x] IMP-T09: Benutzer-Header und eigenes Konto aus DKB-/Volksbank-Export in den Zielvertrag übernehmen. SHA-256-Zeilenhash gemäß ADR 0006 berücksichtigen.
- [x] IMP-T10: HTTP-/Event-Contract einschließlich Benutzer, Konto, Format, Identität, Key und Evolution abstimmen und umsetzen. Abhängig von T04/T09/T12.
- [x] IMP-T11: SHA-256 des vollständigen CSV-Datensatzes berechnen. Hash bei Wiederimport, anderer Zeilenposition, überlappenden Exporten und Parallelität prüfen. Abhängig von T09/T10. Datenbankeindeutigkeit wird separat unter PER-02 umgesetzt.

## Versand und API — IMP-06, IMP-08, IMP-09

- [x] IMP-T12: Q-04 für Bestätigungen, Timeouts, Teilfehler und sichere Wiederholung lösen; endgültige Antwortschemas und Statuscodes festlegen. Mit T09 abstimmen.
- [x] IMP-T13: Bestätigungsergebnisse asynchron auswerten, strukturierte DTOs und Fehlerklassen implementieren. Abhängig von T08/T10/T12.
- [x] IMP-T14: Quarkus-/API- und Kafka-/Registry-Integration einschließlich Ausfallfällen prüfen. Abhängig von T02/T03/T11/T13.
- [x] IMP-T15: Akzeptanzkriterien einzeln gegen Nachweise abgleichen; Docs, Contracts und Lessons Learned aktualisieren. Feature erst danach abschließen.

## Prüfnachweise

- Maven-Paketierung unter JDK 17 einschließlich 26 Unit-Tests und Quarkus-Build erfolgreich.
- Paketierter Dienst gegen einen isolierten Confluent-Kafka- und
  Schema-Registry-Stack 7.5.0. DKB und Volksbank lieferten HTTP 200.
  Ungültiger Buchungstag und fehlender Benutzer-Header lieferten HTTP 400.
  Die Offsets und die drei deserialisierten Avro-Events bestätigten die Zahl
  der Sends, die Benutzer-/Kontofelder und denselben Key beim Wiederimport.
- Unerreichbarer Kafka-Broker lieferte HTTP 503 mit getrennten Zählern.
  Teilbestätigung und nachfolgender Timeout sind zusätzlich im Unit-Test geprüft.
- Die Schema Registry bestätigte BACKWARD-Kompatibilität für Raw und Enriched
  gegenüber den vorherigen Schemas.

Datenbankeindeutigkeit und Klassifizierung werden in den Specs 002 und 003 geprüft.

## Nachprüfung mit Quarkus 4.0.1 am 01.12.2026

- Paketierung und 26 Unit-Tests mit neu generierten Avro-Contracts erfolgreich.
- JVM-Start unter Java 21. Beide CSV-Profile lieferten HTTP 200 mit
  Kafka-Bestätigung. Ein ungültiges Buchungsdatum und ein fehlender
  Benutzer-Header lieferten HTTP 400. Ein Broker-Timeout lieferte HTTP 503.
  Der Consumer las beide Avro-Events und prüfte Konto, Buchungsfelder und
  SHA-256-Key.
- Der Maven-Testlauf für Contracts, Classification und Persistence war
  erfolgreich. Die beiden Spring-Module enthalten derzeit keine eigenen Tests.
- Der Container-Build mit Mandrel 25.0.5.1 erzeugte das native Linux-Binary.
  Am Binary wurden beide CSV-Profile mit HTTP 200, Validierungsfehler mit
  HTTP 400 und ein Kafka-Timeout mit HTTP 503 geprüft. Der Avro-Consumer las
  beide Events aus Kafka und prüfte Buchungsfelder und SHA-256-Keys.

## Profilkorrektur am 07.12.2026

- [x] DKB und Volksbank anhand frischer Exporte den richtigen Formaten
  zuordnen und die Parser- und Servicetests berichtigen (IMP-02 bis IMP-05).
- [x] DKB-Vorspann mit Zeitraum und quotiertem Leerfeld unterstützen.
  Fehlende, ungültige und wiederholte Kontoangaben im Vorspann vor Versand ablehnen
  (IMP-01, IMP-03).
- [x] Quarkus-Paketierung und 30 Unit-Tests ausführen. Die REST-Resource
  direkt mit beiden frischen Exporten und simulierten Kafka-Bestätigungen
  prüfen. DKB ergab 16 und Volksbank 20 Events. Der DKB-Import ohne
  Kontozeile wurde vor dem Versand abgelehnt.
