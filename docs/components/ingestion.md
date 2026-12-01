# Ingestion

Implementiert und lokal mit Kafka und Schema Registry geprüft.
Maßgeblich sind die [Import-Spec](../specs/001-csv-import/spec.md) und der
[HTTP-Vertrag](../../contracts/http/ingestion.openapi.yaml).

Ingestion liest die Benutzer-ID aus `X-User-Id` und wählt das CSV-Profil anhand
von `format`. Die eigene IBAN stammt aus dem Export. DKB und Volksbank mappen
in das [gemeinsame Buchungsmodell](../../contracts/events/transaction-mvp.md).
Die [CSV-Profile](../specs/001-csv-import/csv-profiles.md) beschreiben die
Spalten, das Datumsformat und den Volksbank-Vorspann.

Die REST-Resource delegiert an IngestionService. Factory und Parser sind
CDI-Beans. Der Parser liefert validierte Buchungen samt Zeilenhash. Der
Service veröffentlicht sie anschließend als [RawTransaction](../../contracts/events/raw-transaction.md).
Die HTTP-Resource wartet auf einem Quarkus-Worker auf die Brokerbestätigungen.
Classification und die Datenbankeindeutigkeit gehören in die nachgelagerten
Services.

Start und Konfiguration stehen im [Service-README](../../services/ingest-service/README.md).
