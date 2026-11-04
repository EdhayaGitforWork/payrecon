# PayRecon: Real-Time Payment Reconciliation & Fraud Monitoring Platform

> **Capital One Enterprise Grade Architecture**: Multi-rail payment ingestion, continuous reactive 3-way reconciliation, double-entry sub-ledger invariants, and agentic AI triage (Spring AI + GPT-4o + pgvector).

---

## 🏛️ Architecture Overview

PayRecon is partitioned into distinct bounded contexts:

* **`payrecon-common-domain`**: Shared domain kernel with Java 17 records, sealed interfaces (`TransactionStatus`), and typed Kafka event envelopes.
* **`payrecon-ingestion-service`** (Port `8081`): Webhook ingress with constant-time HMAC verification, Redis idempotency locking (`SET NX EX`), and Resilience4j circuit breakers.
* **`payrecon-fraud-service`** (Port `8082`): Synchronous XGBoost risk scoring pipeline evaluating velocity bursts and baseline amount deviations in sub-50ms.
* **`payrecon-matching-engine`** (Port `8083`): Reactive 3-way reconciliation engine powered by Spring WebFlux and Project Reactor with backpressure boundaries (`limitRate(256)`).
* **`payrecon-ledger-service`** (Port `8084`): Double-entry accounting sub-ledger enforcing SOX 404 balanced invariants ($\sum \text{Debits} == \sum \text{Credits}$).
* **`payrecon-case-management`** (Port `8085`): AI-assisted case management with Spring AI, GPT-4o tool calling (`@Tool`), `pgvector` RAG, structured record validation, and four-eyes review workflows.

---

## 🚀 Getting Started

### 1. Set Antigravity Workspace
Ensure your active workspace in Antigravity IDE is set to:
```
C:\Users\edhay\.gemini\antigravity\scratch\payrecon
```

### 2. Start Local Infrastructure
Run the banking backing services (Kafka KRaft, PostgreSQL with pgvector, Redis, and Prometheus):
```powershell
docker compose up -d
```

### 3. Build & Verify All Modules
Run the project's Maven wrapper:
```powershell
.\mvnw.cmd clean compile
```

---

## 🤖 AI Triage Agent Capabilities
The AI agent runs inside `payrecon-case-management`:
1. **Dynamic Tools**: Dynamically queries merchant contract tiers (`getMerchantContract`) and double-entry ledger breakdowns (`getLedgerAuditBreakdown`).
2. **RAG with pgvector**: Injects the top-5 most semantically similar historical resolved cases into the reasoning prompt.
3. **Structured Outputs**: Formats output strictly into the `CaseRecommendation` Java record via `BeanOutputConverter`.
4. **Hard Confidence Guardrail**: Automatically resolves minor fee breaks when confidence $\ge 0.75$, while routing ambiguous cases to human analysts.
