# ADR 0003: Importvalidierung und Erfolgsgarantie

Status: vom Nutzer am 17.11.2026 während der SDD-Aufnahme beschlossen;
Implementierung offen.

## Kontext

Der bestehende Parser überspringt fehlerhafte Zeilen und ersetzt unlesbare
Datumswerte. Die API meldet Erfolg nach Versandaufrufen ohne deren asynchrone
Bestätigung auszuwerten. Damit ist die Bedeutung eines erfolgreichen Imports
nicht belastbar.

## Entscheidung

1. CSV parsen und anschließend die gesamte Datei vor dem ersten Kafka-Versand
   validieren. Ein Parse- oder Validierungsfehler lehnt den HTTP-Request ab.
   Aus dieser Datei wird kein Event veröffentlicht.
2. Nur ausdrücklich erkannte Informationszeilen ignorieren. Fehlender Betrag
   allein erlaubt kein Überspringen einer Buchungszeile.
3. Erfolg bestätigt Kafka-Veröffentlichung der gemeldeten Events. Klassifizierung
   und PostgreSQL-Speicherung folgen asynchron und sind davon nicht zugesagt.

## Alternativen und Konsequenzen

Ein teilweiser Import gültiger Zeilen wurde zugunsten der dateiweiten
Vorvalidierung verworfen. Ein angenommenes Hintergrund-Importjob-Modell und
eine Antwort erst nach PostgreSQL-Verarbeitung wurden für diese Erfolgsgarantie
nicht gewählt.

Vorvalidierung verlangt, dass Parsing/Validierung vor der Veröffentlichung
abgeschlossen sind. Das aktuelle In-Memory-Modell passt zunächst dazu;
Dateigrößenlimits und spätere Skalierung bleiben zu planen.

Nach vollständiger Validierung sendet der Import Events in Dateireihenfolge
und wartet jeweils auf die Brokerbestätigung. Der Import bricht den Versand
bei einer fehlgeschlagenen Bestätigung oder am konfigurierten Zeitlimit ab.
HTTP 503 meldet die gezählten Bestätigungen. Ein bereits gestarteter Send
ohne Bestätigung hat einen unklaren Ausgang. Die übrigen Buchungen wurden
noch nicht an den Emitter übergeben. Bereits bestätigte Sends bleiben bestehen.

Der Aufrufer kann dieselbe Datei erneut senden. Wiederholte Events behalten
ihre Buchungs-ID. Die geplante Datenbankeindeutigkeit ist in
[ADR 0005](0005-deduplication-in-persistence.md) festgelegt.

## Umsetzung und Nachweis

[Import-Spec](../specs/001-csv-import/spec.md), insbesondere IMP-03 bis IMP-06.
[HTTP-Vertrag](../../contracts/http/ingestion.openapi.yaml).
