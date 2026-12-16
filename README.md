# NoviceBank

[Leer en español](README.es.md)

NoviceBank is a reference microservices banking system for developers starting their backend career. Instead of another to-do list or CRUD, it tackles the problems real distributed systems face: moving money safely under concurrency, retries and partial failures.

Every pattern in the project solves a problem the domain already has, and every decision is documented with the alternatives that were rejected.

## What it does

- Customers open accounts and move money between them.
- **Internal transfers** are recorded as a single double-entry ledger posting in one ACID transaction.
- **Interbank transfers** run as a saga against a simulated external network that is slow, fails and loses responses, with compensation and reconciliation.

## Architecture at a glance

| Component | Responsibility |
|---|---|
| `account-service` | Accounts, balances, fund holds and the double-entry ledger |
| `transfer-service` | Transfer lifecycle, HTTP idempotency and saga orchestration |
| `notification-service` | Customer notifications built from events |
| `api-gateway` | Routing, JWT validation and rate limiting |
| `discovery-server` | Eureka service registry |
| `clearing-network-simulator` | Simulated external interbank network |

Queries travel over HTTP and money-moving commands over Kafka, with a transactional outbox and an idempotent inbox. Read the full design in [docs/arquitectura.md](docs/arquitectura.md) (Spanish).

## Tech stack

Java 21 · Spring Boot 4.2 · Spring Cloud 2026.0 (Gateway, Eureka, LoadBalancer) · Resilience4j · PostgreSQL 18 · Apache Kafka 4.4 (KRaft) · Keycloak 26 · Flyway · OpenTelemetry with Grafana · JUnit 5, Testcontainers, WireMock and ArchUnit · Docker Compose

## Roadmap

Each phase ends with a Git tag (`phase-0`, `phase-1`, …) so you can follow how the design evolves.

| Phase | Delivers | Status |
|---|---|---|
| 0. Foundations | Maven monorepo, Docker Compose infrastructure, CI, architecture rules | ✅ Done |
| 1. Accounts | Open accounts, demo deposits, balances and statements, secured with JWT | ✅ Done |
| 2. Internal transfers | Kafka, outbox, inbox, idempotency and concurrency control | ⏳ Next |
| 3. Edge | Gateway, Eureka, load balancing and circuit breakers | Planned |
| 4. Interbank transfers | Saga, compensation and reconciliation | Planned |
| 5. Operations | Notifications, rate limiting, dashboards and load tests | Planned |
| 6. Deployment | Kubernetes, then AWS | Planned |

## Getting started

### Prerequisites

- Docker Desktop (or Docker Engine with Compose v2)
- JDK 21
- Git

Maven is not required: the project ships with the Maven Wrapper.

### 1. Configure local credentials

```bash
cp .env.example .env
```

On Windows PowerShell: `Copy-Item .env.example .env`. The values are for local use only.

### 2. Start the infrastructure

```bash
docker compose up -d --wait
./infrastructure/scripts/smoke-test.sh
```

The smoke test checks Kafka topics, database isolation and Keycloak tokens. On Windows, run it from Git Bash.

To also start Kafka UI: `docker compose --profile tools up -d`.

### 3. Build and test

```bash
./mvnw verify
```

On Windows PowerShell: `.\mvnw.cmd verify`. Integration tests start PostgreSQL with Testcontainers, so Docker must be running.

### 4. Run account-service

```bash
./mvnw -pl account-service -am package -DskipTests
java -jar account-service/target/account-service-0.1.0-SNAPSHOT.jar
```

It listens on port 8081, applies its Flyway migrations on startup and reads the database credentials from `.env`.

### Local endpoints

| Service | URL |
|---|---|
| account-service | http://localhost:8081 |
| Keycloak admin console | http://localhost:8180 (user `admin`, password from `.env`) |
| Grafana | http://localhost:3000 |
| Kafka UI (`tools` profile) | http://localhost:8085 |
| PostgreSQL | `localhost:5432` |
| Kafka | `localhost:9092` |

### Demo users

The `novicebank` realm is imported on startup with `alice` and `bob` (`CUSTOMER`) and `oscar` (`OPERATOR`). All use the password `NOVICEBANK_DEMO_PASSWORD` from `.env`.

Get a token for local testing:

```bash
curl -s -X POST http://localhost:8180/realms/novicebank/protocol/openid-connect/token \
  -d grant_type=password -d client_id=novicebank-cli -d username=alice \
  --data-urlencode "password=<NOVICEBANK_DEMO_PASSWORD>"
```

The `novicebank-cli` client allows the password grant for local scripts only. Real clients use `novicebank-web` with Authorization Code and PKCE.

### Try the accounts API

With the token in `TOKEN` and an account id in `ACCOUNT`:

```bash
curl -s -X POST http://localhost:8081/api/v1/accounts \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"currency":"USD"}'

curl -s -X POST http://localhost:8081/api/v1/accounts/$ACCOUNT/demo-deposits \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"amount":"500.00","currency":"USD"}'

curl -s http://localhost:8081/api/v1/accounts/$ACCOUNT/entries -H "Authorization: Bearer $TOKEN"
```

Repeating a `POST` with the same `Idempotency-Key` returns the original response with `Idempotent-Replayed: true`. The full contract is in the [use cases](docs/casos-de-uso/README.md).

## Repository layout

```text
novicebank/
├── docs/                  architecture, ADRs, API conventions and use cases (Spanish)
├── infrastructure/        PostgreSQL, Kafka and Keycloak setup, scripts
├── architecture-rules/    shared ArchUnit rules for the hexagonal services
├── account-service/
├── transfer-service/
└── compose.yaml
```

## Documentation

| Document | Content |
|---|---|
| [Architecture](docs/arquitectura.md) | Services, flows, data model, resilience and security |
| [ADRs](docs/adr/README.md) | Architecture decisions and their alternatives |
| [Use cases](docs/casos-de-uso/README.md) | Requirements and acceptance criteria per phase |
| [API conventions](docs/api/convenciones.md) | Authentication, money, idempotency, errors and pagination |
| [Messages](docs/api/mensajes.md) | Kafka topics and contracts |
