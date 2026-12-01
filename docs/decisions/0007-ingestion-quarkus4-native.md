# ADR 0007: Quarkus 4 und Native Image für Ingestion

Beschlossen am 01.12.2026.

## Entscheidung

Ingestion verwendet Quarkus 4.0.1 und kompiliert für Java 21. Der
Quarkus-BOM verwaltet die Abhängigkeiten dieses Dienstes. Die Spring-Boot-Module
verwenden ihren eigenen BOM. Die gemeinsam generierten Avro-Klassen verwenden
Avro 1.12.2 und bleiben für Java 17 kompilierbar.

Der Maven-Build bietet ein optionales Native-Profil. Der Mandrel-Builder für
Java 25 erstellt das Linux-Binary. Die REST-Antworttypen werden explizit für
Reflection registriert. Die Jackson-2-CSV-Erweiterung ergänzt den vorhandenen
Confluent-Serializer 7.5.0. Das Quarkus-REST-Interface verwendet Jackson 3.
Quarkus indexiert das gemeinsam genutzte Contracts-Modul, damit Avro die
generierten Event-Klassen erkennt.

## Begründung und Folgen

Die Migration folgt dem [Quarkus-4-Migrationsleitfaden](https://github.com/quarkusio/quarkus/wiki/Migration-Guide-4.0).
Der gemeinsame Maven-Parent definiert die Modulstruktur und geteilte
Abhängigkeiten. Die getrennten Framework-BOMs vermeiden, dass der
Spring-Stack die Kafka-, Jackson- und Testversionen von Ingestion bestimmt.

Die bestehende Import-Spec gilt für JVM und Native Image. Native-Tests prüfen
den HTTP-Vertrag und tatsächlichen Avro-Versand an Kafka. Build-Befehle stehen
im [Ingest-README](../../services/ingest-service/README.md).
