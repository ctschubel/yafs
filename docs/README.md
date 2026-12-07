# YAFS-Dokumentation

Stand der Bestandsaufnahme: 17.11.2026. Grundlage ist der aktuelle Arbeitsbaum
einschließlich der noch nicht committeten Änderungen.

## Einstieg

| Dokument | Zweck |
| --- | --- |
| [Arbeitsweise](../AGENTS.md) | SDD-Ablauf und Pflege der Dokumentation. |
| [Bestandsaufnahme](current-state.md) | Historische Aufnahme vor dem Refactoring und Verweis auf die aktuellen Prüfungen. |
| [Constitution](constitution.md) | Verbindliche Leitplanken. |
| [Architektur](architecture.md) | Zielbild, technischer Aufbau und Implementierungsstand. |
| [Domäne](domain.md) | Begriffe, Identitäten und fachliche Regeln. |
| [Offene Entscheidungen](open-questions.md) | Noch nicht festgelegte Details und deren Auswirkungen. |
| [Lessons Learned](lessons-learned.md) | Nachgewiesene Erkenntnisse und offene Gegenmaßnahmen. |

## Komponenten und Verträge

- [Ingestion](components/ingestion.md)
- [Classification](components/classification.md)
- [Persistence](components/persistence.md)
- [Contracts](../contracts/README.md): HTTP-Vertrag, Avro-Schemas und Event-Semantik
- [Gemeinsames Buchungsmodell für das MVP](../contracts/events/transaction-mvp.md)
- [CSV-Profile DKB und Volksbank](specs/001-csv-import/csv-profiles.md)

## Entscheidungen

- [0001: Event-getrennte Verarbeitung](decisions/0001-event-driven-pipeline.md)
- [0002: Avro und gemeinsame Contracts](decisions/0002-avro-contracts.md)
- [0003: Importvalidierung und Erfolgsgarantie](decisions/0003-import-validation-and-acknowledgement.md)
- [0004: Kontobezug und Dublettenerkennung](decisions/0004-account-scoped-deduplication.md)
- [0005: Dubletten in Persistence abfangen](decisions/0005-deduplication-in-persistence.md)
- [0006: CSV-Zeilenhash als Buchungsschlüssel](decisions/0006-csv-row-hash.md)
- [0007: Quarkus 4 und Native Image für Ingestion](decisions/0007-ingestion-quarkus4-native.md)
- [0008: Classification bestätigt vollständig verarbeitete Kafka-Batches](decisions/0008-classification-batch-failure.md)
- [0009: Vue 3, TypeScript und Vite für die Umsatzoberfläche](decisions/0009-umsatzoberflaeche-vue.md)

## Features

| Spec | Stand |
| --- | --- |
| [001 CSV-Import](specs/001-csv-import/spec.md) | Ingestion implementiert und lokal bis Kafka geprüft. |
| [002 Klassifizierung](specs/002-rule-based-classification/spec.md) | Implementierung mit [Plan](specs/002-rule-based-classification/plan.md) und [Prüfnachweisen](specs/002-rule-based-classification/tasks.md). |
| [003 Persistenz](specs/003-transaction-persistence/spec.md) | Umsetzung mit [Plan](specs/003-transaction-persistence/plan.md) und [Prüfnachweisen](specs/003-transaction-persistence/tasks.md). |
| [004 Neuklassifizierung](specs/004-transaction-reclassification/spec.md) | Entwurf für die gezielte Neuklassifizierung gespeicherter Buchungen nach Spec 002 und 003. |
| [005 Umsatzoberfläche](specs/005-umsatzoberflaeche/spec.md) | Umsatzliste mit Suche, gruppierte Auswertung und Monatsdiagramm implementiert. [Umsetzung und Prüfnachweise](specs/005-umsatzoberflaeche/plan.md#prüfnachweise). |

Beim Import dokumentieren [Plan](specs/001-csv-import/plan.md) und
[Aufgaben](specs/001-csv-import/tasks.md) die Umsetzung.

## Wie der Status zu lesen ist

- **Bestand:** in Code, Konfiguration oder Schema nachweisbar; kein automatischer Laufzeitnachweis.
- **Beschlossen:** ausdrücklich festgelegtes Sollverhalten; kann noch Implementierungsarbeit benötigen.
- **Zielbild/Entwurf:** aus bisherigen Dokumenten übernommen und noch zu präzisieren.
- **Offen:** keine belastbare Entscheidung vorhanden; keine implizite Implementierungsvorgabe.
- **Geprüft:** nur die ausdrücklich beschriebene Prüfung ist erfolgt.

Specs und Contracts werden mit zukünftigen Änderungen gepflegt. Die
Bestandsaufnahme dokumentiert einen Zeitpunkt; sie ersetzt keine aktuellen
Testergebnisse. Änderungen am Anwendungscode sind nicht Teil dieser Aufnahme.
