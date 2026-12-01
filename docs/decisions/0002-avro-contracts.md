# ADR 0002: Avro und gemeinsame Contracts

Status: bestehende Ausgangsentscheidung; am 17.11.2026 aus Schemas, POMs und
vorhandener Dokumentation rekonstruiert.

## Kontext und Entscheidung

RawTransaction und EnrichedTransaction werden als Avro-Records im Maven-Modul
`contracts` definiert. Das Avro-Maven-Plugin erzeugt daraus Java-Klassen. Die
Services beziehen das Contracts-Artefakt; Confluent Schema Registry ist Teil
der geplanten Serialisierungs- und Evolutionsstrategie.

Die bestehenden Schemas verwenden Strings für Identität, Datum und Betrag.
Die vorherige Dokumentation begründet diese Vereinfachung mit dem MVP. Eine
frühere tatsächlich implementierte Decimal-Variante wird hier nicht behauptet.

## Konsequenzen

Strukturelle Typisierung ersetzt keine fachliche Validierung: Ein String kann
ein ungültiges Datum oder einen unzulässigen Betrag enthalten. Semantik,
Identität und Zustellungsverhalten werden neben den Schemas dokumentiert.

Das gemeinsame Maven-Artefakt erleichtert die Generierung, erzeugt aber eine
Build-Abhängigkeit. Bestehende gespeicherte Events und laufende Consumer müssen
bei Änderungen trotzdem berücksichtigt werden. Ein erfolgreicher gemeinsamer
Build ist kein Nachweis kompatibler Schemaevolution.

Die bisher genannte BACKWARD-Kompatibilität ist eine Absicht. Eine aktive
Registry-Einstellung und ein Kompatibilitätstest sind derzeit nicht belegt.
Konkrete Evolutions- und Rolloutregeln werden bei der ersten Schemaänderung
festgelegt. Eine historische Bewertung von JSON, Protobuf oder anderen
Alternativen ist nicht dokumentiert.

## Nachweise

- [Schema-Build](../../contracts/pom.xml)
- [Contracts und deren Status](../../contracts/README.md)
