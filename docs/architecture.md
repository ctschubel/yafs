# YAFS Architecture Documentation

## 1. System Overview

YAFS (Yet Another Finance Service) is an event-driven data platform for processing and analyzing financial transactions. The system demonstrates modern FinTech backend patterns using a clean architecture with clear separation of concerns.

### Scope
- CSV import of bank transactions
- Real-time transaction enrichment and classification
- Persistent storage with PostgreSQL
- Optional search and analytics via Elasticsearch

### Out of Scope
- User authentication/authorization
- Real-time dashboard or UI
- ML-based fraud detection
- Multi-currency support

---

## 2. Architecture Principles

| Principle | Rationale |
|-----------|-----------|
| **Event-Driven** | Decoupling services enables independent scaling and replay capability |
| **Immutable Events** | Financial data must not be mutated; new insights create new events |
| **Single Source of Truth** | PostgreSQL holds the authoritative state; Kafka is only for transport |
| **Loose Coupling** | Services communicate via events, not direct API calls |
| **Fail Fast** | Invalid data is rejected early in the pipeline |

---

## 3. Technology Stack

| Component | Technology | Justification |
|-----------|------------|---------------|
| Ingestion | Quarkus | Fast startup, low memory, ideal for burst traffic |
| Processing | Spring Boot | Rich ecosystem, mature ecosystem for business logic |
| Streaming | Apache Kafka | Industry standard, reliable delivery, replay capability |
| Schema Registry | Confluent Schema Registry | Schema management, evolution, validation |
| Storage | PostgreSQL | ACID compliance, reliable for financial data |
| Search (optional) | Elasticsearch | Full-text search, aggregations |
| Build | Maven | Monorepo with multi-module setup |

---

## 4. Data Flow

```
CSV/REST → Ingestion Service → Kafka (raw-transactions)
                                         ↓
                              Classification Service
                                         ↓
                              Kafka (enriched-transactions)
                                         ↓
                              Persistence Service
                                         ↓
                              PostgreSQL → Elasticsearch (optional)
```

### Pipeline Stages

1. **Ingestion**: Validates, normalizes, publishes raw events
2. **Classification**: Enriches with merchant normalization, categories
3. **Persistence**: Stores final transaction, builds search index

---

## 5. Component Design

### Ingestion Service (Quarkus)

**Responsibilities:**
- Accept CSV uploads via REST API (text/plain)
- Auto-detect bank format (DKB, Volksbank supported)
- Parse and normalize transaction data
- Publish to `raw-transactions` topic

**Supported CSV Formats:**
| Format | Detection | Parser Class |
|--------|-----------|--------------|
| DKB | Contains "Bezeichnung Auftragskonto" | `DkbCsvParser` |
| Volksbank | Contains "Buchungsdatum" | `VolksbankCsvParser` |

**API Contract:**
```yaml
POST /api/v1/transactions/import
Content-Type: text/plain

Response: {"status": "success", "imported": 25}
```

**Output Event:**
```avro
{
  "transactionId": "string",
  "timestamp": "string (ISO-8601 date)",
  "amount": "string (decimal)",
  "currency": "string",
  "merchant": "string",
  "description": "string",
  "source": "string"
}
```

---

### Classification Service (Spring Boot)

**Responsibilities:**
- Consume `raw-transactions`
- Normalize merchant names
- Assign categories
- Detect recurring payments
- Publish to `enriched-transactions`

**Business Rules:**
- Category mapping (merchant → category)
- Recurring detection (same merchant + regular interval)

---

### Persistence Service (Spring Boot)

**Responsibilities:**
- Consume `enriched-transactions`
- Store in PostgreSQL
- Optional: Index in Elasticsearch

**Schema:**
```sql
transactions (
  id UUID PRIMARY KEY,
  transaction_id VARCHAR(255) UNIQUE,
  timestamp TIMESTAMP,
  amount DECIMAL(19,4),
  currency VARCHAR(3),
  merchant VARCHAR(255),
  merchant_normalized VARCHAR(255),
  category VARCHAR(50),
  description TEXT,
  source VARCHAR(50),
  is_recurring BOOLEAN,
  created_at TIMESTAMP DEFAULT NOW()
)
```

---

## 6. Event Schema Design (Apache Avro)

We use Apache Avro with Confluent Schema Registry for type-safe event serialization with schema evolution support.

### Schema Registry
- **URL**: http://localhost:8081
- **Compatibility**: BACKWARD (consumers can read old schemas)

### Raw Transaction Event (Avro)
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

**Note:** Simplified to string types for MVP. Can be enhanced to proper uuid/timestamp/decimal types in future.

### Enriched Transaction Event (Avro)
```avro
{
  "type": "record",
  "name": "EnrichedTransaction",
  "namespace": "yafs.events",
  "fields": [
    {"name": "transactionId", "type": "string"},
    {"name": "timestamp", "type": "string"},
    {"name": "amount", "type": "string"},
    {"name": "currency", "type": "string", "default": "EUR"},
    {"name": "merchant", "type": "string"},
    {"name": "merchantNormalized", "type": "string"},
    {"name": "category", "type": "string"},
    {"name": "description", "type": "string"},
    {"name": "source", "type": "string"},
    {"name": "isRecurring", "type": "boolean", "default": false}
  ]
}
```

### Topics & Schema Mapping
| Topic | Schema | Key |
|-------|--------|-----|
| raw-transactions | RawTransaction | transactionId |
| enriched-transactions | EnrichedTransaction | transactionId |

---

## 7. Error Handling Strategy

| Scenario | Strategy |
|----------|----------|
| Invalid CSV | Reject with 400, log details |
| Kafka publish failure | Retry 3x, then dead-letter queue |
| Classification failure | Skip, log to error topic, alert |
| Database write failure | Retry, escalate to alert |

---

## 8. Scalability Considerations

- **Ingestion**: Stateless, horizontal scaling via Kubernetes
- **Classification**: Consumer groups for parallel processing
- **Persistence**: Connection pooling, read replicas (future)
- **Kafka**: Partitioning by transactionId for ordering

---

## 9. Testing Strategy

- **Unit Tests**: JUnit 5 per service
- **Integration Tests**: Testcontainers for Kafka, PostgreSQL
- **Contract Tests**: Consumer-driven contracts between services

---

## 10. Observability

- **Logging**: Structured JSON logs (JSON Log Layout)
- **Metrics**: Micrometer → Prometheus
- **Tracing**: OpenTelemetry (optional)
- **Health Checks**: Spring Boot Actuator + Quarkus Health

---

## 11. Future Considerations

- OpenAPI/Swagger documentation
- GitHub Actions CI/CD pipeline
- Kubernetes manifests (Helm charts)
- Fraud detection module
- Multi-currency support
- Real-time notifications

---

## 12. Directory Structure

```
yafs/
├── services/
│   ├── ingest-service/          # Quarkus - CSV ingestion
│   │   └── README.md           # Service documentation
│   ├── classification-service/ # Spring Boot (TODO)
│   └── persistence-service/    # Spring Boot (TODO)
├── contracts/                   # Avro schemas
├── infrastructure/             # Docker Compose
├── docs/
│   └── architecture.md
└── pom.xml
```

> Note: Test data (CSV files) are excluded via `.gitignore` and should be placed in service-specific test resources.