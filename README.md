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
| `notification-service` | Email notifications to customers, built from events |
| `api-gateway` | Single entry point: routing, JWT validation, CORS and per-user rate limiting |
| `discovery-server` | Eureka service registry |
| `clearing-network-simulator` | Simulated external interbank network |

Queries travel over HTTP and money-moving commands over Kafka, with a transactional outbox and an idempotent inbox. Read the full design in [docs/arquitectura.md](docs/arquitectura.md) (Spanish).

## Tech stack

Java 21 · Spring Boot 4.2 · Spring Cloud 2026.0 (Gateway, Eureka, LoadBalancer) · Resilience4j · PostgreSQL 18 · Apache Kafka 4.4 (KRaft) · Keycloak 26 · Flyway · OpenTelemetry with Grafana · JUnit 5, Testcontainers and ArchUnit · Docker (multi-stage images) and Docker Compose

## Roadmap

Each phase ends with a Git tag (`phase-0`, `phase-1`, …) so you can follow how the design evolves.

| Phase | Delivers | Status |
|---|---|---|
| 0. Foundations | Maven monorepo, Docker Compose infrastructure, CI, architecture rules | ✅ Done |
| 1. Accounts | Open accounts, demo deposits, balances and statements, secured with JWT | ✅ Done |
| 2. Internal transfers | Kafka, outbox, inbox, idempotency, concurrency control and distributed tracing | ✅ Done |
| 3. Edge | Gateway, Eureka, two account instances, load balancing, retries and circuit breaker | ✅ Done |
| 4. Interbank transfers | Saga, compensation, reconciliation and manual review against a simulated network | ✅ Done |
| 5. Operations | Email notifications, rate limiting, dashboards and load tests | ✅ Done |
| 6. Containers | A Docker image per service and the whole system with Docker Compose | ✅ Done |

Kubernetes and AWS are not part of the project: AWS needs a paid account, and an orchestrator is better learned on its own than on top of everything else here. The images are ready for whoever wants to take that step ([ADR 0030](docs/adr/0030-imagenes-docker-y-sistema-completo-en-compose.md)).

## Getting started

### Prerequisites

- Docker Desktop (or Docker Engine with Compose v2), with at least 8 GB of memory to run the whole system
- Git
- JDK 21, only to build and test with Maven or run the services as jars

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

On Windows PowerShell: `.\mvnw.cmd verify`. Integration tests start PostgreSQL and Kafka with Testcontainers (plus Mailpit for notification-service), and the end-to-end tests in `e2e-tests` also start Keycloak and Mailpit and run the packaged jars: discovery-server, two account-service instances, transfer-service, notification-service, the gateway, which every request goes through, and the clearing network simulator. Docker must be running.

### 4. Run the services

#### Option A: everything in Docker

```bash
docker compose --profile app up -d --build --wait
./infrastructure/scripts/app-smoke-test.sh
```

The `app` profile adds the services to the infrastructure: discovery-server, two account-service instances, transfer-service, notification-service, the gateway and the clearing network simulator. Each service has its own multi-stage `Dockerfile` (for example, [`account-service/Dockerfile`](account-service/Dockerfile)): Maven compiles the module inside Docker, and the image only gets its Spring Boot layers on top of a JRE, running as a non-root user. The build context is the repository root because Maven needs the parent `pom.xml`. The first build takes a few minutes because it downloads the Maven dependencies; later builds reuse the cache. Compose starts the services in order and waits for their health checks.

The application smoke test checks both account-service instances in Eureka, sends an internal transfer through the gateway until it is `COMPLETED` and finds its email in Mailpit. Only the gateway (8080), the Eureka dashboard (8761) and the simulator (8090) are published on the host. `docker compose --profile app down` stops everything; add `--volumes` to also delete the data.

#### Option B: the services as jars

Useful to debug a service from the IDE. Stop the `app` profile first: both options use the same ports.

```bash
./mvnw package -DskipTests
java -jar discovery-server/target/discovery-server-0.1.0-SNAPSHOT.jar
java -jar account-service/target/account-service-0.1.0-SNAPSHOT.jar
SERVER_PORT=8084 java -jar account-service/target/account-service-0.1.0-SNAPSHOT.jar
java -jar clearing-network-simulator/target/clearing-network-simulator-0.1.0-SNAPSHOT.jar
java -jar transfer-service/target/transfer-service-0.1.0-SNAPSHOT.jar
java -jar notification-service/target/notification-service-0.1.0-SNAPSHOT.jar
java -jar api-gateway/target/api-gateway-0.1.0-SNAPSHOT.jar
```

Run each process in its own terminal, starting with discovery-server: the others register with it. Start the clearing network simulator before transfer-service: otherwise its first calls are refused and open the circuit breaker towards the network for a few seconds. The second account-service instance is optional and only changes the port; on PowerShell, set `$env:SERVER_PORT=8084` before `java -jar`. Each service applies its Flyway migrations on startup and reads its database credentials from `.env`.

Every request goes through the gateway on port 8080. The service ports stay open for debugging. CORS is closed by default: to call the API from a browser, start the gateway with `GATEWAY_CORS_ALLOWED_ORIGINS` (for example, `http://localhost:5173`). Each user can make 120 requests per minute and create 10 transfers per minute; beyond that, the gateway answers `429` with `Retry-After`. Tune it with `GATEWAY_RATE_LIMIT_CAPACITY` and `GATEWAY_TRANSFER_CREATION_LIMIT_CAPACITY`.

### Local endpoints

| Service | URL |
|---|---|
| api-gateway | http://localhost:8080 |
| Eureka dashboard | http://localhost:8761 |
| account-service | http://localhost:8081 and http://localhost:8084 (jars only) |
| transfer-service | http://localhost:8082 (jars only) |
| notification-service | http://localhost:8083 (jars only; Actuator only: it has no public API) |
| clearing-network-simulator | http://127.0.0.1:8090 (its `/admin` API has no authentication, so it only listens on the loopback interface) |
| Keycloak admin console | http://localhost:8180 (user `admin`, password from `.env`) |
| Grafana | http://localhost:3000 (NoviceBank folder: service health and business) |
| Mailpit (test emails) | http://localhost:8025 (SMTP on `localhost:1025`) |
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
curl -s -X POST http://localhost:8080/api/v1/accounts \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"currency":"USD"}'

curl -s -X POST http://localhost:8080/api/v1/accounts/$ACCOUNT/demo-deposits \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"amount":"500.00","currency":"USD"}'

curl -s http://localhost:8080/api/v1/accounts/$ACCOUNT/entries -H "Authorization: Bearer $TOKEN"
```

Repeating a `POST` with the same `Idempotency-Key` returns the original response with `Idempotent-Replayed: true`. The full contract is in the [use cases](docs/casos-de-uso/README.md).

### Try a transfer

With `ACCOUNT` funded and the number of an account of `bob` in `DESTINATION`:

```bash
curl -s -i -X POST http://localhost:8080/api/v1/transfers \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d "{\"sourceAccountId\":\"$ACCOUNT\",\"destinationAccountNumber\":\"$DESTINATION\",\"amount\":\"150.00\",\"currency\":\"USD\"}"

curl -s http://localhost:8080/api/v1/transfers/$TRANSFER -H "Authorization: Bearer $TOKEN"
curl -s "http://localhost:8080/api/v1/transfers?status=COMPLETED" -H "Authorization: Bearer $TOKEN"
```

The `POST` answers `202 Accepted` with the transfer `PENDING` and a `Location` header. account-service posts it in the ledger through Kafka, and a moment later the transfer is `COMPLETED` or `REJECTED` with its reason. While it is `PENDING`, the query answers with `Retry-After: 1`. In Grafana (Explore, Tempo) the whole flow appears as a single trace across the gateway and both services.

### Try an interbank transfer

An interbank transfer adds `type` and the destination bank code. The account number is the beneficiary's at the other bank (6 to 20 digits):

```bash
curl -s -i -X POST http://localhost:8080/api/v1/transfers \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d "{\"type\":\"INTERBANK\",\"sourceAccountId\":\"$ACCOUNT\",\"destinationBankCode\":\"ACMEBK01\",\"destinationAccountNumber\":\"40021937\",\"amount\":\"250.00\",\"currency\":\"USD\"}"
```

The funds are reserved first, so `availableBalance` drops while `balance` stays until the network accepts the payment. The simulator decides by the last digits of the account number:

| Ends in | The network | The transfer |
|---|---|---|
| `9001` | Rejects it: the account does not exist | `REJECTED` with `BENEFICIARY_ACCOUNT_NOT_FOUND`, funds released |
| `9002` | Accepts it but the answer is lost | `CONFIRMATION_UNKNOWN`, then reconciled to `COMPLETED` |
| `9003` | Loses the first delivery | `CONFIRMATION_UNKNOWN`, resent with the same reference, then `COMPLETED` |
| `9004` | Never decides | `MANUAL_REVIEW` when the reconciliation window (15 min) runs out |
| `9005` | Answers `503` | Stays `FUNDS_RESERVED` and is retried |
| Anything else | Accepts it | `COMPLETED` |

To see the manual review without waiting 15 minutes, start transfer-service with `NOVICEBANK_RECONCILIATION_WINDOW=40s`. Then, with a token of `oscar` in `OPERATOR_TOKEN`:

```bash
curl -s http://localhost:8080/api/v1/manual-reviews -H "Authorization: Bearer $OPERATOR_TOKEN"

curl -s -X POST http://localhost:8080/api/v1/manual-reviews/$TRANSFER/resolution \
  -H "Authorization: Bearer $OPERATOR_TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d '{"decision":"CONFIRM","note":"Beneficiary bank confirmed the credit by phone."}'
```

`CONFIRM` captures the funds and `DISCARD` releases them. Before applying the decision, transfer-service asks the network again and answers `409` if the network has already decided otherwise. The simulator's `/admin` API can settle a pending payment or cut the network off; it is documented in [UC-07](docs/casos-de-uso/UC-07-transferencia-interbancaria.md).

## Repository layout

```text
novicebank/
├── docs/                  architecture, ADRs, API conventions and use cases (Spanish)
├── contracts/             JSON Schema of the Kafka messages
├── infrastructure/        PostgreSQL, Kafka, Keycloak and Grafana setup, scripts
├── architecture-rules/    shared ArchUnit rules for the hexagonal services
├── discovery-server/      Eureka service registry
├── api-gateway/           single entry point
├── account-service/       each service module has its own Dockerfile
├── transfer-service/
├── notification-service/ email notices built from transfer events
├── clearing-network-simulator/ simulated external interbank network
├── e2e-tests/             end-to-end tests against the packaged services
├── load-tests/            Gatling load tests (`load` profile)
└── compose.yaml           infrastructure, plus the services with the `app` profile
```

## Documentation

| Document | Content |
|---|---|
| [Architecture](docs/arquitectura.md) | Services, flows, data model, resilience and security |
| [ADRs](docs/adr/README.md) | Architecture decisions and their alternatives |
| [Use cases](docs/casos-de-uso/README.md) | Requirements and acceptance criteria per phase |
| [API conventions](docs/api/convenciones.md) | Authentication, money, idempotency, errors and pagination |
| [Messages](docs/api/mensajes.md) | Kafka topics and contracts |
| [Load tests](docs/pruebas-de-carga.md) | How to run them, results and resilience tuning |
