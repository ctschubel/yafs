# Ingest Service

The Ingest Service is the entry point for importing financial transaction data into the YAFS platform. It handles CSV files from different banks and transforms them into a standardized Avro event format for Kafka.

## Purpose

- **Single Entry Point**: REST API accepts CSV imports from various bank formats
- **Normalization**: Transforms different CSV structures into a unified event model
- **Publishing**: Sends standardized events to Kafka (`raw-transactions` topic)

## Architecture

```
CSV File → REST Endpoint → Parser (DKB/Volksbank) → Domain Model → Kafka (Avro)
```

## Supported Formats

| Bank | Format Details |
|------|----------------|
| **DKB** | Semicolon-separated, columns like "Buchungstag", "Betrag", "Name Zahlungsbeteiligter" |
| **Volksbank** | Semicolon-separated, columns like "Buchungsdatum", "Betrag (€)", "Zahlungspflichtige*r" |

The service auto-detects the format based on CSV headers.

## Domain Model

### Transaction (Internal)

```java
public class Transaction {
    private UUID transactionId;    // Generated UUID
    private LocalDate timestamp;   // Booking date
    private BigDecimal amount;     // Transaction amount
    private String currency;       // EUR (default)
    private String merchant;      // Counterparty name
    private String description;   // Remittance information
    private String source;        // "DKB" or "Volksbank"
}
```

### RawTransaction (Avro - Kafka)

```avro
{
  "type": "record",
  "name": "RawTransaction",
  "namespace": "yafs.events",
  "fields": [
    {"name": "transactionId", "type": "string"},
    {"name": "timestamp", "type": "string"},
    {"name": "amount", "type": "string"},
    {"name": "currency", "type": "string", "default": "EUR"},
    {"name": "merchant", "type": "string"},
    {"name": "description", "type": "string"},
    {"name": "source", "type": "string"}
  ]
}
```

## Design Decisions

### Why separate Parser Interface?

The `TransactionParser` interface allows easy extensibility:

```java
public interface TransactionParser {
    String getFormatName();  // For logging/debugging
    List<Transaction> parse(String csvContent);
}
```

Adding support for a new bank (e.g., Comdirect) only requires:
1. Create new parser class implementing `TransactionParser`
2. Register in `CsvParserFactory`
3. No changes to business logic needed

### Why CSV parsing in the service?

CSV is the most common export format for German banks. Other formats (JSON, XML, API) can be added later as additional parsers implementing the same interface.

### Why Avro for Kafka?

- Schema Registry ensures type safety
- Backward compatibility when schema evolves
- Industry standard for event streaming

### Why not Decimal type in Avro?

Initially used `decimal` type but simplified to `string` for the MVP. The classification service handles amount parsing. Can be migrated to proper decimal later.

## API

### Import Transactions

```bash
POST /api/v1/transactions/import
Content-Type: text/plain

<CSV content>
```

**Response:**
```json
{"status": "success", "imported": 25}
```

### Health Check

```bash
GET /api/v1/transactions/health
```

## Configuration

`src/main/resources/application.properties`:

```properties
# Kafka
kafka.bootstrap.servers=localhost:9092
schema.registry.url=http://localhost:8081

# HTTP
quarkus.http.port=8080
```

## Dependencies

- **Quarkus**: REST endpoints, CDI, health checks
- **Apache Commons CSV**: CSV parsing
- **Confluent Kafka Avro Serializer**: Schema Registry integration
- **YAFS Contracts**: Avro schema definitions

## Running

```bash
# Start infrastructure
docker compose -f infrastructure/docker-compose.yml up -d

# Start service
cd services/ingest-service
mvn quarkus:dev
```

## Testing

Test CSV files should be placed in `services/ingest-service/src/test/resources/` for unit tests.