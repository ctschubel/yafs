# YAFS – Yet Another Finance Service

YAFS is an event-driven finance data platform for processing and analyzing transactions. The project's goal is to demonstrate a realistic backend architecture that uses typical patterns from modern data/FinTech systems.

---

## 🧠 Architecture Overview

The system is based on an **event-driven pipeline** with immutable transaction events.

```text
Client / CSV Import
        ↓
Ingestion Service (Quarkus)
        ↓
Apache Kafka (raw-transactions)
        ↓
Classification Service (Spring Boot)
        ↓
Apache Kafka (enriched-transactions)
        ↓
Persistence Service (Spring Boot)
        ↓
PostgreSQL (Source of Truth)
        ↓
(optional) Elasticsearch (Search / Analytics Index)
```

---

## ⚙️ Components

### 1. Ingestion Service (Quarkus)

The Ingestion Service is the only synchronous entry point into the system.

**Tasks:**

* CSV import of bank transactions
* Validation and normalization
* Transformation into a unified event format
* Publishing to Kafka

**Technology:**

* Quarkus
* Kafka Producer
* REST API

**Why Quarkus?**

* Fast startup time
* Efficient resource consumption
* Well suited for "burst traffic" in the ingestion layer

---

### 2. Classification Service (Spring Boot)

This service enriches raw transactions with additional information.

**Tasks:**

* Merchant normalization
* Category assignment (e.g., Food, Travel, Subscription)
* Detection of recurring payments
* Rule-based classification (later expandable)

**Technology:**

* Spring Boot
* Kafka Consumer/Producer

---

### 3. Persistence Service (Spring Boot)

The Persistence Service is responsible for permanent storage and optional search indexes.

**Tasks:**

* Storage of final transactions
* Aggregations and reporting foundation
* optional: Building a search index

**Technology:**

* PostgreSQL (Source of Truth)
* optional Elasticsearch for search & analytics
* Kafka Consumer

---

## 📬 Event Streaming

The system uses:

* Apache Kafka

### Topics:

* `raw-transactions`
* `enriched-transactions`
* `alerts` (optional extension)

### Properties:

* Immutable events
* At-least-once delivery
* Consumers can scale independently

---

## 🧱 Data Model (Simplified)

### Raw Transaction

```json
{
  "transactionId": "uuid",
  "timestamp": "2026-05-15T12:00:00",
  "amount": 49.99,
  "currency": "EUR",
  "merchant": "REWE",
  "description": "Kartenzahlung REWE Hamburg",
  "source": "ING"
}
```

### Enriched Transaction

```json
{
  "transactionId": "uuid",
  "category": "Groceries",
  "merchantNormalized": "REWE",
  "isRecurring": false
}
```

---

## 🗄️ Storage Strategy

### PostgreSQL (System of Record)

* Structured, relational storage
* ACID guarantees
* Reporting & aggregations via SQL

### Elasticsearch (optional)

* Full-text search
* Flexible filters
* Fast aggregated queries

**Example Queries:**

* "All Amazon purchases > 100€"
* "All restaurant expenses in the last month"

---

## 🐳 Infrastructure

Local development is done entirely via Docker Compose:

* Kafka Cluster
* PostgreSQL
* optional Elasticsearch + Kibana
* All services

Base:

* Docker

Start:

```bash
docker compose up
```

---

## 📦 Build System

The project uses a Monorepo with Maven Multi-Module Setup:

* Apache Maven

Modules:

* ingest-service
* classification-service
* persistence-service

Advantages:

* Shared build structure
* Simple local development
* Clear separation of domains

---

## 📁 Repository Structure

```text
yafs/
├── services/
│   ├── ingest-service (Quarkus)
│   ├── classification-service (Spring Boot)
│   ├── persistence-service (Spring Boot)
│
├── contracts/
├── infrastructure/
│   ├── docker-compose.yml
│
├── docs/
│   ├── architecture.md
│
└── pom.xml
```

---

## 🎯 Design Decisions

### Why event-driven?

* Decoupling of services
* Simple horizontal scaling
* Robust processing (replay possible)

---

### Why immutable events?

* Financial data should not be modified
* New insights → new events instead of updates
* Better traceability

---

### Why PostgreSQL + optional Elasticsearch?

* PostgreSQL as a reliable data foundation
* Elasticsearch only for optimized search
* Clear separation: truth vs. query optimization

---

## 🚀 Project Goal

This project serves as a demonstrator for:

* Event-driven architecture
* Kafka-based data pipelines
* Microservice design (lightweight)
* Realistic FinTech data processing
* Production-ready backend patterns

---

If you want, I can help you next with:

* Specific **Maven Parent POM Setup**
* **Kafka Topic Design + Partitioning Strategy**
* Or a **Docker Compose Setup that is actually directly startable**

That would be the point where the project goes from "good idea" to "real showcase system."