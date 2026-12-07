# Implementierungsplan: CSV-Import

Umsetzungsplan zur [Spec](spec.md). Die [Aufgaben](tasks.md) erfassen
die Ergebnisse der Umsetzung und die Testnachweise.

## Voraussetzungen und feste Grenzen

Die drei bestehenden Services und das Contracts-Modul bleiben die Ausgangsbasis.
Avro-Dateien werden nicht allein zur Dokumentationsorganisation verschoben.
Eine neue Datenbank, ein zusätzlicher Service oder direkte Servicekommunikation
für Dubletten ist noch nicht entschieden. Keine Lösung vorschnell aus der
bestehenden UUID-Erzeugung ableiten.

## A. Build und Laufzeitbasis reproduzierbar machen — IMP-09

1. Fehlende Maven-Abhängigkeiten in einer geeigneten Umgebung auflösen und
   einen frischen Testlauf dokumentieren. Den aktuellen Offline-Abbruch nicht
   mit einem Anwendungsfehler verwechseln.
2. Pluginversionen und Compilerziel prüfen; keine beiläufigen Stack-Upgrades.
3. Factory/Parser über eine von CDI unterstützte Registrierung und Sammlung
   bereitstellen; Framework-Test für den tatsächlichen Injektionspfad ergänzen.
4. Host-/Container-Listener, Registry-Serializer und getrennte HTTP-Ports prüfen.
   Integrationstest statt bloßer Annahme automatischer Serializererkennung.

## B. Parser und Validierung trennen — IMP-02 bis IMP-05

Unterstützte Header-, Datums- und Informationszeilenprofile anhand
synthetischer repräsentativer Fixtures festlegen (Q-03). Den Parser über die
explizite Formatangabe auswählen. Pflichtspalten gegen das gewählte Profil
prüfen und fehlende oder unbekannte Formatangaben ablehnen.

Parsing soll Daten, erkannte Informationszeilen und strukturierte Fehler mit
Zeilenbezug liefern bzw. konsistent ablehnen. Erst nach vollständiger
Validierung mit der Veröffentlichung beginnen. Strikte Datumsauflösung mit
korrekter Jahressemantik verwenden; bei zweistelligen Jahren den unterstützten
Jahresbereich festlegen. Kein Fallback auf das Tagesdatum.

Betrag, Vorzeichen, Währung und Gegenpartei entsprechend dem Profil prüfen.
Leerer Betrag allein kennzeichnet keine Informationszeile. Bestehende Tests
zum pauschalen Überspringen auf die beschlossene Regel umstellen.

## C. Benutzer, Konto und Wiederimport entwerfen — IMP-01, IMP-07, IMP-08

Die Benutzer-ID kommt aus `X-User-Id`. Das Konto wird gemäß den
[CSV-Profilen](csv-profiles.md) aus dem Export ermittelt.
Das Hashverfahren steht in [ADR 0006](../../decisions/0006-csv-row-hash.md).
Dazu sind diese Schritte nötig:

- den Benutzer-Header auslesen und für alle Buchungen übernehmen;
- die eigene IBAN aus dem DKB-Vorspann oder bei Volksbank aus den
  Buchungszeilen ermitteln;
- den vollständigen CSV-Datensatz einschließlich der Originalformatierung
  aus dem Parserpfad für SHA-256 bereitstellen;
- Reproduzierbarkeit des Hashs in überlappenden Exporten, bei parallelem Import
  und nach Neustart prüfen.

HTTP-Vertrag, Event-Contracts und Evolution auf das
[gemeinsame Buchungsmodell](../../../contracts/events/transaction-mvp.md)
abstimmen. Die DKB-IBAN der Umsatzzeile ist kein Beleg für das Exportkonto.

Die stabile Buchungs-ID in Raw- und Enriched-Events erhalten. Persistence
prüft sie beim Speichern gegen einen eindeutigen Datenbankschlüssel. Die
Reaktion auf widersprüchlichen Inhalt unter derselben ID gesondert spezifizieren.
Wiederholte Veröffentlichungen sind zulässig. Ihre Bestätigungen zählen in
der Importantwort. Der Schutz beim Schreiben folgt
[ADR 0005](../../decisions/0005-deduplication-in-persistence.md) und PER-02.

## D. Bestätigt veröffentlichen — IMP-06, IMP-08, IMP-09

CompletionStages der Veröffentlichungen auswerten und Ergebnisse strukturiert
zur Resource zurückführen. Nicht durch unbedachtes Blockieren eines
Quarkus-Eventloops eine neue Laufzeitstörung einführen; passendes asynchrones
Resource-/Servicemodell wählen.

Q-04 klärt Timeout, Teilbestätigungen, unbekannte Ergebnisse und Wiederholung.
Dateiweite Vorvalidierung allein garantiert keine Kafka-Atomizität. Einen
eventuellen Transaktionsansatz gesondert begründen, falls er erforderlich ist.

Antworten als serialisierte DTOs statt JSON-Stringverkettung erzeugen.
Validierungs-, Infrastruktur- und unbekannte Versandfehler unterscheiden.
Feldnamen, Zählerbedeutung und Statuscodes im Contract festlegen, bevor Code
darauf aufbaut. Konto-/Idempotenzstrategie mit diesen Fehlerfällen abgleichen.

## E. Nachweise und Abschluss

| Ebene | Nachweis |
| --- | --- |
| Parser/Factory | Gültige Profile, Pflichtspalten, echte Datumswerte, ungültige Tage, Informationszeilen und Bankname im Verwendungszweck. |
| Importservice | Keine Sends bei Validierungsfehlern; kontrollierte positive/negative/späte Bestätigungen und Timeouts. |
| Identität/Zustand | Gleicher Hash bei Wiederimport, anderer Position und überlappenden Dateien. Identischer CSV-Text nutzt pro Benutzer und Konto einen Schlüssel. Getrennte Konten, Neustart und Parallelität prüfen. |
| Quarkus/API | Tatsächliche CDI-Verdrahtung, Request-/Response-Vertrag, JSON-Escaping und passende Fehlerklassen. |
| Kafka/Registry | Avro-Roundtrip, tatsächliche Keys und Brokerfehler; keine behaupteten Garantien allein aus Mocks. |

Die lokale Integrationsprüfung verwendet einen separaten Kafka- und
Registry-Stack. Das Verhalten bei einer teilweise bestätigten Veröffentlichung
wird zusätzlich mit einem kontrollierten Emitter getestet.
