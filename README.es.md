# NoviceBank

[Read in English](README.md)

NoviceBank es un sistema bancario de referencia, basado en microservicios, para quienes empiezan su carrera en backend. En lugar de otra lista de tareas o un CRUD, aborda los problemas de los sistemas distribuidos reales: mover dinero de forma segura con concurrencia, reintentos y fallos parciales.

Cada patrón del proyecto resuelve un problema que el dominio ya tiene, y cada decisión está documentada junto con las alternativas descartadas.

## Qué hace

- Los clientes abren cuentas y mueven dinero entre ellas.
- Las **transferencias internas** se registran como un único asiento de partida doble, en una transacción ACID.
- Las **transferencias interbancarias** se ejecutan como una saga contra una red externa simulada que tarda, falla y pierde respuestas, con compensación y conciliación.

## Arquitectura en resumen

| Componente | Responsabilidad |
|---|---|
| `account-service` | Cuentas, saldos, reservas de fondos y libro mayor de partida doble |
| `transfer-service` | Ciclo de vida de la transferencia, idempotencia HTTP y orquestación de la saga |
| `notification-service` | Notificaciones al cliente construidas a partir de eventos |
| `api-gateway` | Enrutado, validación de JWT y límite de peticiones |
| `discovery-server` | Registro de servicios con Eureka |
| `clearing-network-simulator` | Red interbancaria externa simulada |

Las consultas viajan por HTTP y las órdenes que mueven dinero, por Kafka, con outbox transaccional e inbox idempotente. El diseño completo está en [docs/arquitectura.md](docs/arquitectura.md).

## Stack

Java 21 · Spring Boot 4.2 · Spring Cloud 2026.0 (Gateway, Eureka, LoadBalancer) · Resilience4j · PostgreSQL 18 · Apache Kafka 4.4 (KRaft) · Keycloak 26 · Flyway · OpenTelemetry con Grafana · JUnit 5, Testcontainers, WireMock y ArchUnit · Docker Compose

## Hoja de ruta

Cada fase termina con una etiqueta Git (`phase-0`, `phase-1`, …) para que se pueda seguir la evolución del diseño.

| Fase | Entrega | Estado |
|---|---|---|
| 0. Cimientos | Monorepo Maven, infraestructura en Docker Compose, CI y reglas de arquitectura | ✅ Terminada |
| 1. Cuentas | Apertura de cuentas, depósitos de demostración, saldos y extractos, con JWT | ✅ Terminada |
| 2. Transferencias internas | Kafka, outbox, inbox, idempotencia, control de concurrencia y trazas distribuidas | ✅ Terminada |
| 3. Borde | Gateway, Eureka, balanceo de carga y circuit breakers | ⏳ Siguiente |
| 4. Transferencias interbancarias | Saga, compensación y conciliación | Planificada |
| 5. Operación | Notificaciones, límite de peticiones, dashboards y pruebas de carga | Planificada |
| 6. Despliegue | Kubernetes y después AWS | Planificada |

## Puesta en marcha

### Requisitos

- Docker Desktop (o Docker Engine con Compose v2)
- JDK 21
- Git

No hace falta instalar Maven: el proyecto incluye Maven Wrapper.

### 1. Configurar las credenciales locales

```bash
cp .env.example .env
```

En PowerShell: `Copy-Item .env.example .env`. Los valores solo sirven en local.

### 2. Levantar la infraestructura

```bash
docker compose up -d --wait
./infrastructure/scripts/smoke-test.sh
```

El smoke test comprueba los topics de Kafka, el aislamiento entre bases de datos y los tokens de Keycloak. En Windows, ejecútalo desde Git Bash.

Para levantar también Kafka UI: `docker compose --profile tools up -d`.

### 3. Compilar y probar

```bash
./mvnw verify
```

En PowerShell: `.\mvnw.cmd verify`. Las pruebas de integración arrancan PostgreSQL y Kafka con Testcontainers. Las de punta a punta, en `e2e-tests`, arrancan además Keycloak y los dos servicios empaquetados. Docker debe estar en marcha.

### 4. Arrancar los servicios

```bash
./mvnw package -DskipTests
java -jar account-service/target/account-service-0.1.0-SNAPSHOT.jar
java -jar transfer-service/target/transfer-service-0.1.0-SNAPSHOT.jar
```

Arranca cada servicio en su propia terminal. account-service escucha en el puerto 8081 y transfer-service en el 8082. Cada uno aplica sus migraciones de Flyway al arrancar y lee las credenciales de su base de datos del `.env`.

### Endpoints locales

| Servicio | URL |
|---|---|
| account-service | http://localhost:8081 |
| transfer-service | http://localhost:8082 |
| Consola de administración de Keycloak | http://localhost:8180 (usuario `admin`, contraseña en `.env`) |
| Grafana | http://localhost:3000 |
| Kafka UI (perfil `tools`) | http://localhost:8085 |
| PostgreSQL | `localhost:5432` |
| Kafka | `localhost:9092` |

### Usuarios de demostración

El realm `novicebank` se importa al arrancar con `alice` y `bob` (`CUSTOMER`) y `oscar` (`OPERATOR`). Todos usan la contraseña `NOVICEBANK_DEMO_PASSWORD` del `.env`.

Para obtener un token de prueba:

```bash
curl -s -X POST http://localhost:8180/realms/novicebank/protocol/openid-connect/token \
  -d grant_type=password -d client_id=novicebank-cli -d username=alice \
  --data-urlencode "password=<NOVICEBANK_DEMO_PASSWORD>"
```

El cliente `novicebank-cli` admite el flujo de contraseña solo para scripts locales. Los clientes reales usan `novicebank-web` con Authorization Code y PKCE.

### Probar la API de cuentas

Con el token en `TOKEN` y el identificador de una cuenta en `ACCOUNT`:

```bash
curl -s -X POST http://localhost:8081/api/v1/accounts \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"currency":"USD"}'

curl -s -X POST http://localhost:8081/api/v1/accounts/$ACCOUNT/demo-deposits \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"amount":"500.00","currency":"USD"}'

curl -s http://localhost:8081/api/v1/accounts/$ACCOUNT/entries -H "Authorization: Bearer $TOKEN"
```

Repetir un `POST` con la misma `Idempotency-Key` devuelve la respuesta original con `Idempotent-Replayed: true`. El contrato completo está en los [casos de uso](docs/casos-de-uso/README.md).

### Probar una transferencia

Con fondos en `ACCOUNT` y el número de una cuenta de `bob` en `DESTINATION`:

```bash
curl -s -i -X POST http://localhost:8082/api/v1/transfers \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d "{\"sourceAccountId\":\"$ACCOUNT\",\"destinationAccountNumber\":\"$DESTINATION\",\"amount\":\"150.00\",\"currency\":\"USD\"}"

curl -s http://localhost:8082/api/v1/transfers/$TRANSFER -H "Authorization: Bearer $TOKEN"
curl -s "http://localhost:8082/api/v1/transfers?status=COMPLETED" -H "Authorization: Bearer $TOKEN"
```

El `POST` responde `202 Accepted` con la transferencia `PENDING` y una cabecera `Location`. account-service la registra en el libro mayor a través de Kafka, y poco después la transferencia está `COMPLETED`, o `REJECTED` con su motivo. Mientras está `PENDING`, la consulta responde con `Retry-After: 1`. En Grafana (Explore, Tempo) todo el flujo aparece como una sola traza que recorre los dos servicios.

## Estructura del repositorio

```text
novicebank/
├── docs/                  arquitectura, ADR, convenciones de la API y casos de uso
├── contracts/             JSON Schema de los mensajes de Kafka
├── infrastructure/        configuración de PostgreSQL, Kafka y Keycloak, y scripts
├── architecture-rules/    reglas de ArchUnit compartidas por los servicios hexagonales
├── account-service/
├── transfer-service/
├── e2e-tests/             pruebas de punta a punta contra los servicios empaquetados
└── compose.yaml
```

## Documentación

| Documento | Contenido |
|---|---|
| [Arquitectura](docs/arquitectura.md) | Servicios, flujos, modelo de datos, resiliencia y seguridad |
| [ADR](docs/adr/README.md) | Decisiones de arquitectura y sus alternativas |
| [Casos de uso](docs/casos-de-uso/README.md) | Requisitos y criterios de aceptación por fase |
| [Convenciones de la API](docs/api/convenciones.md) | Autenticación, importes, idempotencia, errores y paginación |
| [Mensajes](docs/api/mensajes.md) | Topics y contratos de Kafka |
