# ADR 0001: Event-getrennte Verarbeitung

Status: bestehende dokumentierte Ausgangsentscheidung, am 17.11.2026 aus README,
Architekturbeschreibung und Modulstruktur rekonstruiert. Kein nachträglich
behaupteter Implementierungsnachweis.

## Kontext

YAFS soll realistische Backend-Muster für die Verarbeitung von Bankumsätzen
demonstrieren. Import, Anreicherung und dauerhafte Speicherung besitzen
unterschiedliche Verantwortlichkeiten.

## Entscheidung

Ingestion → Kafka `raw-transactions` → Classification → Kafka
`enriched-transactions` → Persistence → PostgreSQL. Quarkus ist für den Import,
Spring Boot für die nachgelagerten Services vorgesehen. PostgreSQL bildet den
führenden Datenbestand; Elasticsearch ist ein optionaler Suchindex.

## Begründung und Konsequenzen

Die bisherigen Dokumente nennen lose Kopplung, getrennte Skalierung und Replay
als Motive. Dafür müssen Zustellungsfehler, Wiederholungen und Schemaänderungen
explizit behandelt werden. Event-Veröffentlichung bedeutet noch keine
abgeschlossene Verarbeitung. Kafka-Retention begrenzt die Replay-Möglichkeit;
dies ist keine Event-Sourcing-Zusage.

Eine historische Bewertung von Alternativen ist im Repository nicht belegt.
Der zusätzliche Betriebsaufwand der drei Services und zweier Frameworks wird
als Konsequenz sichtbar gehalten, ohne eine frühere Alternativenprüfung zu erfinden.

## Nachweise

- [Architektur und heutiger Stand](../architecture.md)
- [Maven-Reactor](../../pom.xml)
- [Infrastruktur](../../infrastructure/docker-compose.yml)

Fehlende Consumer, Speicherlogik und Laufzeitprüfungen stehen in der
[Bestandsaufnahme](../current-state.md).
