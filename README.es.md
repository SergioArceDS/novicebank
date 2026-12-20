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
| `notification-service` | Avisos por correo al cliente a partir de eventos |
| `api-gateway` | Punto de entrada único: enrutado, validación de JWT, CORS y límite de peticiones por usuario |
| `discovery-server` | Registro de servicios con Eureka |
| `clearing-network-simulator` | Red interbancaria externa simulada |

Las consultas viajan por HTTP y las órdenes que mueven dinero, por Kafka, con outbox transaccional e inbox idempotente. El diseño completo está en [docs/arquitectura.md](docs/arquitectura.md).

## Stack

Java 21 · Spring Boot 4.2 · Spring Cloud 2026.0 (Gateway, Eureka, LoadBalancer) · Resilience4j · PostgreSQL 18 · Apache Kafka 4.4 (KRaft) · Keycloak 26 · Flyway · OpenTelemetry con Grafana · JUnit 5, Testcontainers y ArchUnit · Docker (imágenes multi-stage) y Docker Compose

## Hoja de ruta

Cada fase termina con una etiqueta Git (`phase-0`, `phase-1`, …) para que se pueda seguir la evolución del diseño.

| Fase | Entrega | Estado |
|---|---|---|
| 0. Cimientos | Monorepo Maven, infraestructura en Docker Compose, CI y reglas de arquitectura | ✅ Terminada |
| 1. Cuentas | Apertura de cuentas, depósitos de demostración, saldos y extractos, con JWT | ✅ Terminada |
| 2. Transferencias internas | Kafka, outbox, inbox, idempotencia, control de concurrencia y trazas distribuidas | ✅ Terminada |
| 3. Borde | Gateway, Eureka, dos instancias de cuentas, balanceo de carga, reintentos y circuit breaker | ✅ Terminada |
| 4. Transferencias interbancarias | Saga, compensación, conciliación y revisión manual contra una red simulada | ✅ Terminada |
| 5. Operación | Avisos por correo, límite de peticiones, dashboards y pruebas de carga | ✅ Terminada |
| 6. Contenedores | Una imagen Docker por servicio y el sistema completo con Docker Compose | ✅ Terminada |

Kubernetes y AWS no forman parte del proyecto: AWS necesita una cuenta de pago, y un orquestador se aprende mejor por separado que encima de todo lo demás. Las imágenes quedan listas para quien quiera dar ese paso ([ADR 0030](docs/adr/0030-imagenes-docker-y-sistema-completo-en-compose.md)).

## Puesta en marcha

### Requisitos

- Docker Desktop (o Docker Engine con Compose v2), con al menos 8 GB de memoria para el sistema completo
- Git
- JDK 21, solo para compilar y probar con Maven o arrancar los servicios como jars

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

En PowerShell: `.\mvnw.cmd verify`. Las pruebas de integración arrancan PostgreSQL y Kafka con Testcontainers, y Mailpit en las de notification-service. Las de punta a punta, en `e2e-tests`, arrancan además Keycloak, Mailpit y los jars empaquetados: discovery-server, dos instancias de account-service, transfer-service, notification-service, el gateway, por el que entran todas las peticiones, y el simulador de la red de compensación. Docker debe estar en marcha.

### 4. Arrancar los servicios

#### Opción A: todo en Docker

```bash
docker compose --profile app up -d --build --wait
./infrastructure/scripts/app-smoke-test.sh
```

El perfil `app` añade los servicios a la infraestructura: discovery-server, dos instancias de account-service, transfer-service, notification-service, el gateway y el simulador de la red de compensación. Cada servicio tiene su propio `Dockerfile` multi-stage (por ejemplo, [`account-service/Dockerfile`](account-service/Dockerfile)): Maven compila el módulo dentro de Docker, y la imagen recibe solo sus capas de Spring Boot sobre un JRE, con un usuario sin privilegios. El contexto de build es la raíz del repositorio porque Maven necesita el `pom.xml` padre. El primer build tarda unos minutos porque descarga las dependencias de Maven; los siguientes reutilizan la caché. Compose arranca los servicios en orden y espera a sus healthchecks.

El smoke test de la aplicación comprueba las dos instancias de account-service en Eureka, envía una transferencia interna por el gateway hasta que queda `COMPLETED` y busca su correo en Mailpit. En el host solo se publican el gateway (8080), el panel de Eureka (8761) y el simulador (8090). `docker compose --profile app down` lo para todo; con `--volumes` borra también los datos.

#### Opción B: los servicios como jars

Sirve para depurar un servicio desde el IDE. Para antes el perfil `app`: las dos opciones usan los mismos puertos.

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

Arranca cada proceso en su propia terminal y, primero, discovery-server: los demás se registran en él. Arranca el simulador de la red antes que transfer-service: si no, sus primeras llamadas se rechazan y abren durante unos segundos el circuit breaker hacia la red. La segunda instancia de account-service es opcional y solo cambia el puerto; en PowerShell, `$env:SERVER_PORT=8084` antes del `java -jar`. Cada servicio aplica sus migraciones de Flyway al arrancar y lee las credenciales de su base de datos del `.env`.

Todas las peticiones entran por el gateway, en el puerto 8080. Los puertos de los servicios siguen abiertos para depurar. CORS está cerrado por defecto: para llamar desde un navegador, arranca el gateway con `GATEWAY_CORS_ALLOWED_ORIGINS` (por ejemplo, `http://localhost:5173`). Cada usuario puede hacer 120 peticiones por minuto y crear 10 transferencias por minuto; al superarlo, el gateway responde `429` con `Retry-After`. Se ajusta con `GATEWAY_RATE_LIMIT_CAPACITY` y `GATEWAY_TRANSFER_CREATION_LIMIT_CAPACITY`.

### Endpoints locales

| Servicio | URL |
|---|---|
| api-gateway | http://localhost:8080 |
| Panel de Eureka | http://localhost:8761 |
| account-service | http://localhost:8081 y http://localhost:8084 (solo como jars) |
| transfer-service | http://localhost:8082 (solo como jars) |
| notification-service | http://localhost:8083 (solo como jars; solo Actuator: no tiene API pública) |
| clearing-network-simulator | http://127.0.0.1:8090 (su API `/admin` no tiene autenticación, por eso solo escucha en la interfaz local) |
| Consola de administración de Keycloak | http://localhost:8180 (usuario `admin`, contraseña en `.env`) |
| Grafana | http://localhost:3000 (carpeta NoviceBank: salud de los servicios y negocio) |
| Mailpit (correos de prueba) | http://localhost:8025 (SMTP en `localhost:1025`) |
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
curl -s -X POST http://localhost:8080/api/v1/accounts \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"currency":"USD"}'

curl -s -X POST http://localhost:8080/api/v1/accounts/$ACCOUNT/demo-deposits \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" -d '{"amount":"500.00","currency":"USD"}'

curl -s http://localhost:8080/api/v1/accounts/$ACCOUNT/entries -H "Authorization: Bearer $TOKEN"
```

Repetir un `POST` con la misma `Idempotency-Key` devuelve la respuesta original con `Idempotent-Replayed: true`. El contrato completo está en los [casos de uso](docs/casos-de-uso/README.md).

### Probar una transferencia

Con fondos en `ACCOUNT` y el número de una cuenta de `bob` en `DESTINATION`:

```bash
curl -s -i -X POST http://localhost:8080/api/v1/transfers \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d "{\"sourceAccountId\":\"$ACCOUNT\",\"destinationAccountNumber\":\"$DESTINATION\",\"amount\":\"150.00\",\"currency\":\"USD\"}"

curl -s http://localhost:8080/api/v1/transfers/$TRANSFER -H "Authorization: Bearer $TOKEN"
curl -s "http://localhost:8080/api/v1/transfers?status=COMPLETED" -H "Authorization: Bearer $TOKEN"
```

El `POST` responde `202 Accepted` con la transferencia `PENDING` y una cabecera `Location`. account-service la registra en el libro mayor a través de Kafka, y poco después la transferencia está `COMPLETED`, o `REJECTED` con su motivo. Mientras está `PENDING`, la consulta responde con `Retry-After: 1`. En Grafana (Explore, Tempo) todo el flujo aparece como una sola traza que recorre el gateway y los dos servicios.

### Probar una transferencia interbancaria

Una interbancaria añade `type` y el código del banco destino. El número de cuenta es el del beneficiario en el otro banco (de 6 a 20 dígitos):

```bash
curl -s -i -X POST http://localhost:8080/api/v1/transfers \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d "{\"type\":\"INTERBANK\",\"sourceAccountId\":\"$ACCOUNT\",\"destinationBankCode\":\"ACMEBK01\",\"destinationAccountNumber\":\"40021937\",\"amount\":\"250.00\",\"currency\":\"USD\"}"
```

Primero se reservan los fondos: `availableBalance` baja y `balance` no cambia hasta que la red acepta el pago. El simulador decide por los últimos dígitos del número de cuenta:

| Termina en | La red | La transferencia |
|---|---|---|
| `9001` | La rechaza: la cuenta no existe | `REJECTED` con `BENEFICIARY_ACCOUNT_NOT_FOUND` y fondos liberados |
| `9002` | La acepta, pero se pierde la respuesta | `CONFIRMATION_UNKNOWN` y, tras conciliarla, `COMPLETED` |
| `9003` | Pierde el primer envío | `CONFIRMATION_UNKNOWN`, se reenvía con la misma referencia y termina `COMPLETED` |
| `9004` | Nunca decide | `MANUAL_REVIEW` al agotarse el plazo de conciliación (15 min) |
| `9005` | Responde `503` | Sigue en `FUNDS_RESERVED` y se reintenta |
| Cualquier otro | La acepta | `COMPLETED` |

Para ver la revisión manual sin esperar 15 minutos, arranca transfer-service con `NOVICEBANK_RECONCILIATION_WINDOW=40s`. Después, con un token de `oscar` en `OPERATOR_TOKEN`:

```bash
curl -s http://localhost:8080/api/v1/manual-reviews -H "Authorization: Bearer $OPERATOR_TOKEN"

curl -s -X POST http://localhost:8080/api/v1/manual-reviews/$TRANSFER/resolution \
  -H "Authorization: Bearer $OPERATOR_TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d '{"decision":"CONFIRM","note":"El banco destino confirmó el abono por teléfono."}'
```

`CONFIRM` captura los fondos y `DISCARD` los libera. Antes de aplicar la decisión, transfer-service vuelve a preguntar a la red y responde `409` si la red ya decidió lo contrario. La API `/admin` del simulador permite resolver un pago pendiente o cortar la red; está documentada en [UC-07](docs/casos-de-uso/UC-07-transferencia-interbancaria.md).

## Estructura del repositorio

```text
novicebank/
├── docs/                  arquitectura, ADR, convenciones de la API y casos de uso
├── contracts/             JSON Schema de los mensajes de Kafka
├── infrastructure/        configuración de PostgreSQL, Kafka, Keycloak y Grafana, y scripts
├── architecture-rules/    reglas de ArchUnit compartidas por los servicios hexagonales
├── discovery-server/      registro de servicios con Eureka
├── api-gateway/           punto de entrada único
├── account-service/       cada módulo de servicio tiene su propio Dockerfile
├── transfer-service/
├── notification-service/ avisos por correo a partir de los eventos de transferencias
├── clearing-network-simulator/ red interbancaria externa simulada
├── e2e-tests/             pruebas de punta a punta contra los servicios empaquetados
├── load-tests/            pruebas de carga con Gatling (perfil `load`)
└── compose.yaml           infraestructura y, con el perfil `app`, los servicios
```

## Documentación

| Documento | Contenido |
|---|---|
| [Arquitectura](docs/arquitectura.md) | Servicios, flujos, modelo de datos, resiliencia y seguridad |
| [ADR](docs/adr/README.md) | Decisiones de arquitectura y sus alternativas |
| [Casos de uso](docs/casos-de-uso/README.md) | Requisitos y criterios de aceptación por fase |
| [Convenciones de la API](docs/api/convenciones.md) | Autenticación, importes, idempotencia, errores y paginación |
| [Mensajes](docs/api/mensajes.md) | Topics y contratos de Kafka |
| [Pruebas de carga](docs/pruebas-de-carga.md) | Cómo lanzarlas, resultados y ajustes de resiliencia |
