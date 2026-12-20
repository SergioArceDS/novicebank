# NoviceBank: diseño y arquitectura

Estado: **v0.9**, 19 de diciembre de 2026. Las seis fases están implementadas: cuentas en account-service, transferencias internas entre account-service y transfer-service, el borde, con api-gateway, discovery-server y dos instancias de account-service, las transferencias interbancarias contra clearing-network-simulator, con conciliación y revisión manual, y la operación: avisos por correo en notification-service, límite de peticiones en el gateway, logs y dashboards en Grafana y pruebas de carga con Gatling, y los contenedores: una imagen Docker por servicio y el sistema completo con Docker Compose. Las decisiones de base están confirmadas en la [sección 12](#12-decisiones-confirmadas).

| Documento | Contenido |
|---|---|
| [Casos de uso](casos-de-uso/README.md) | Requisitos y criterios de aceptación por fase |
| [Convenciones de la API](api/convenciones.md) | Autenticación, importes, idempotencia, errores y paginación |
| [Mensajes](api/mensajes.md) | Topics y contratos de Kafka |
| [ADR](adr/README.md) | Decisiones de arquitectura y sus alternativas |

## 1. Objetivo

NoviceBank es un mini banco de demostración que permite abrir cuentas y mover dinero entre ellas. Es un proyecto de referencia para desarrolladores backend sin experiencia que quieren un portafolio con problemas reales de sistemas distribuidos, no otro CRUD.

El criterio para incluir una tecnología es que resuelva un problema que el dominio ya tiene. Cada patrón debe poder explicarse en una entrevista con la pregunta "¿qué pasaría si lo quitas?".

### Invariantes del sistema

El proyecto está bien hecho si estas reglas se cumplen siempre, también con reintentos, caídas y concurrencia:

1. **El dinero no se crea ni se destruye.** La suma de todos los asientos contables, por moneda, es cero.
2. **Ninguna cuenta de cliente gasta más de lo que tiene.** El saldo disponible nunca es negativo.
3. **Una orden se ejecuta una sola vez**, aunque el cliente, Kafka o la red la repitan.
4. **Toda transferencia llega a un estado final** o queda señalada para revisión manual.
5. **Cada cliente solo ve y mueve su propio dinero.**

### Fuera de alcance en la v1

Frontend, tarjetas, préstamos, intereses, comisiones, cambio de divisas, un proceso real de verificación de identidad (KYC) y el despliegue en Kubernetes o en la nube.

## 2. La decisión que da forma al diseño

Una transferencia entre dos cuentas del mismo banco **no necesita una saga**. Si ambas cuentas viven en la misma base de datos, una transacción ACID es más simple y más segura. Separar el débito y el crédito en dos servicios solo para usar una saga sería complejidad artificial.

Por eso hay dos tipos de transferencia, y cada uno justifica patrones distintos:

| Tipo | Problema | Solución |
|---|---|---|
| **Interna** (NoviceBank → NoviceBank) | Concurrencia y atomicidad | Un único asiento contable en una transacción ACID |
| **Interbancaria** (NoviceBank → otro banco) | Un tercero lento, que falla y que no participa en nuestra transacción | Saga con reserva de fondos, compensación y conciliación |

## 3. Componentes

```mermaid
flowchart TB
    client["Cliente (Swagger UI / Postman)"]
    kc["Keycloak"]
    gw["api-gateway"]
    eureka["discovery-server (Eureka)"]

    subgraph negocio["Servicios de negocio"]
        acc["account-service (x2)"]
        trf["transfer-service"]
        ntf["notification-service"]
    end

    accdb[("account_db")]
    trfdb[("transfer_db")]
    ntfdb[("notification_db")]
    kafka{{"Kafka"}}
    net["clearing-network-simulator (sistema externo)"]
    mail["Mailpit (correo local)"]

    client -->|"login OIDC"| kc
    client -->|"REST + JWT"| gw
    gw --> acc
    gw --> trf
    trf -->|"consulta HTTP balanceada"| acc
    trf -->|"HTTP con Resilience4j"| net
    trf <-->|"comandos y eventos"| kafka
    acc <-->|"comandos y eventos"| kafka
    kafka -->|"eventos de transferencia"| ntf
    ntf -->|"SMTP"| mail
    ntf -.->|"correo del cliente"| kc
    acc --- accdb
    trf --- trfdb
    ntf --- ntfdb
    gw -.->|"descubrimiento"| eureka
    trf -.->|"descubrimiento"| eureka
    acc -.->|"registro"| eureka
```

Los tres servicios de negocio y el gateway se registran en Eureka. El diagrama solo dibuja las relaciones más relevantes.

`account-service` corre con **dos instancias** a propósito, por tres motivos:

- **Balanceo de carga:** sin varias instancias, Eureka y Spring Cloud LoadBalancer no tendrían nada que repartir.
- **Concurrencia real:** un `synchronized` o un lock en memoria solo protege a una instancia. Con dos, el único control válido sobre el saldo es el de la base de datos, que es lo que pasa en producción.
- **Kafka:** las dos instancias forman un consumer group y se reparten las particiones. Si una cae, la otra asume su trabajo. El grupo se llama como el listener (`ledger-commands`; en transfer-service, `ledger-events`), porque Spring Kafka usa el `id` de `@KafkaListener` como `group.id`. Por eso ningún servicio configura `spring.kafka.consumer.group-id`, salvo notification-service, cuyo listener desactiva ese comportamiento.

Se elige `account-service` porque es el que más tráfico recibe y el que guarda el dinero. Escalar el resto no enseñaría nada nuevo.

| Componente | Responsabilidad | No hace |
|---|---|---|
| **account-service** | Cuentas, saldos, reservas de fondos y libro mayor. Única autoridad sobre el dinero. | No sabe qué es una red interbancaria |
| **transfer-service** | Ciclo de vida de la transferencia, idempotencia HTTP y orquestación de la saga | No modifica ni guarda saldos |
| **notification-service** | Avisos por correo al cliente, construidos a partir de eventos ([ADR 0022](adr/0022-avisos-por-correo-con-mailpit.md)) | No participa en la decisión de transferir ni tiene API pública |
| **api-gateway** | Enrutado, validación de JWT, limpieza de cabeceras, CORS y límite de peticiones por usuario ([ADR 0019](adr/0019-responsabilidades-del-gateway-en-el-borde.md), [ADR 0026](adr/0026-limite-de-peticiones-por-usuario-en-el-gateway.md)) | No contiene lógica de negocio ni comprueba roles |
| **discovery-server** | Registro de instancias con Eureka ([ADR 0018](adr/0018-descubrimiento-con-eureka-y-balanceo-en-el-cliente.md)) | No se registra a sí mismo |
| **clearing-network-simulator** | Simula la red externa: demoras, errores, rechazos y respuestas perdidas | No se registra en Eureka porque representa a un tercero |

**No hay `customer-service` en la v1.** Keycloak ya resuelve registro, login, contraseñas y roles. Un servicio propio de usuarios solo guardaría nombre y correo, y además habría que mantenerlo sincronizado con Keycloak: sería un CRUD sin reglas de negocio. Las cuentas guardan el `sub` del token como identificador del propietario. Tendría sentido añadirlo con un proceso de alta con reglas propias, como verificación de identidad (KYC) o límites por perfil de cliente.

## 4. Comunicación entre servicios

> Las consultas van por HTTP. Las órdenes que mueven dinero van por Kafka.

- **HTTP síncrono:** `transfer-service` hace una validación previa en `account-service` (`POST /api/v1/transfer-eligibility-checks`, con los datos en el cuerpo para que el número de cuenta no aparezca en la URL). Comprueba que las cuentas existen, están activas y comparten moneda, que la de origen pertenece al usuario y que el saldo disponible alcanza. Sirve para responder errores de inmediato.
- **Kafka:** si `account-service` está caído, la orden espera en el topic y se procesa al volver. No se pierde ni bloquea al cliente.

La validación previa es una ayuda, no una garantía: los datos pueden cambiar un instante después. `account-service` **vuelve a validar todo** al ejecutar la orden, incluida la propiedad de la cuenta. Eso permite un fallback legítimo: con el circuito abierto, la transferencia se acepta como `PENDING` y la decisión queda en manos de la validación definitiva.

### Topics

| Topic | Productor | Consumidor | Mensajes |
|---|---|---|---|
| `ledger.commands.v1` | transfer | account | `PostInternalTransfer`, `ReserveFunds`, `CaptureFunds`, `ReleaseFunds` |
| `ledger.events.v1` | account | transfer | `InternalTransferPosted`, `FundsReserved`, `FundsCaptured`, `FundsReleased`, `LedgerCommandRejected` |
| `transfer.events.v1` | transfer | notification | `TransferCompleted`, `TransferRejected`, `TransferUnderReview` |

- **Clave de partición:** `transferId`, para conservar el orden dentro de cada transferencia.
- **Sobre común:** `messageId`, `type`, `schemaVersion`, `occurredAt` y `payload`. El contexto de traza viaja en la cabecera `traceparent`, que hace de identificador de correlación. El contrato completo está en [`api/mensajes.md`](api/mensajes.md).
- **Formato:** JSON con JSON Schema versionado en el repositorio. Avro con Schema Registry queda como extensión.
- **Errores:** reintentos acotados con backoff para fallos transitorios y un dead-letter topic (DLT) por cada topic consumido. Un rechazo de negocio, como saldo insuficiente, es un evento normal y nunca va al DLT.

## 5. Flujos principales

### 5.1 Transferencia interna

```mermaid
sequenceDiagram
    actor C as Cliente
    participant G as api-gateway
    participant T as transfer-service
    participant K as Kafka
    participant A as account-service
    participant N as notification-service

    C->>G: POST /api/v1/transfers + Idempotency-Key
    G->>T: Petición con JWT
    T->>A: Validación previa (HTTP)
    A-->>T: Cuentas válidas
    Note over T: Una transacción: clave + transferencia PENDING + outbox
    T-->>C: 202 Accepted + Location
    T->>K: PostInternalTransfer
    K->>A: PostInternalTransfer
    Note over A: Una transacción: inbox + asiento + saldos + outbox
    A->>K: InternalTransferPosted
    K->>T: InternalTransferPosted
    Note over T: COMPLETED
    T->>K: TransferCompleted
    K->>N: TransferCompleted
    C->>G: GET /api/v1/transfers/{id}
    G-->>C: 200 COMPLETED
```

La respuesta es `202 Accepted` porque, en ese momento, el dinero todavía no se ha movido. Responder `201` como si hubiera terminado sería mentirle al cliente.

### 5.2 Transferencia interbancaria

```mermaid
sequenceDiagram
    participant T as transfer-service
    participant A as account-service
    participant R as Red interbancaria

    T->>A: ReserveFunds (Kafka)
    A-->>T: FundsReserved
    T->>R: POST /payments (reference = transferId)
    alt Aceptado
        R-->>T: ACCEPTED
        T->>A: CaptureFunds
        A-->>T: FundsCaptured
        Note over T: COMPLETED
    else Rechazado
        R-->>T: REJECTED
        T->>A: ReleaseFunds (compensación)
        A-->>T: FundsReleased
        Note over T: REJECTED
    else Timeout: resultado desconocido
        Note over T: CONFIRMATION_UNKNOWN, la reserva se mantiene
        loop Conciliación con backoff
            T->>R: GET /payments/{reference}
        end
        Note over T: Continúa como aceptado o rechazado
    end
```

**Un timeout no es un rechazo.** La red pudo haber procesado el pago y haberse perdido la respuesta. Si liberásemos los fondos, el cliente tendría el dinero de vuelta y el destinatario también lo habría recibido. Solo se compensa ante un rechazo explícito.

- Si la red responde que no conoce la referencia, se reenvía con la **misma** referencia. Es seguro porque la red es idempotente.
- Si la red contesta `202 PROCESSING` al envío, se trata como un timeout: la transferencia pasa a `CONFIRMATION_UNKNOWN` y la conciliación pregunta hasta tener una respuesta definitiva.
- Si se agota el plazo de conciliación, la transferencia pasa a `MANUAL_REVIEW` con los fondos aún reservados.
- **Revisión manual:** un operador confirma o descarta la transferencia con una nota obligatoria. Antes de aplicar la decisión se vuelve a consultar a la red, y si su respuesta definitiva la contradice se rechaza con `409`. Cada intento, aceptado o no, queda en una tabla de auditoría ([ADR 0025](adr/0025-auditoria-de-la-resolucion-manual.md)).
- La llamada a la red ocurre fuera de cualquier transacción de base de datos, para no retener conexiones mientras se espera a un tercero.

### 5.3 Estados de la transferencia

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> COMPLETED: interna contabilizada
    PENDING --> REJECTED: orden rechazada
    PENDING --> FUNDS_RESERVED: interbancaria reservada
    FUNDS_RESERVED --> CAPTURING: red acepta
    FUNDS_RESERVED --> RELEASING: red rechaza
    FUNDS_RESERVED --> CONFIRMATION_UNKNOWN: timeout
    CONFIRMATION_UNKNOWN --> CAPTURING: conciliada, aceptada
    CONFIRMATION_UNKNOWN --> RELEASING: conciliada, rechazada
    CONFIRMATION_UNKNOWN --> MANUAL_REVIEW: plazo agotado
    MANUAL_REVIEW --> CAPTURING: operador confirma
    MANUAL_REVIEW --> RELEASING: operador descarta
    CAPTURING --> COMPLETED
    RELEASING --> REJECTED
    COMPLETED --> [*]
    REJECTED --> [*]
```

Las transiciones viven en el agregado `Transfer`. Un evento duplicado o tardío que no corresponda al estado actual se ignora y se registra. Un vigilante detecta las transferencias que llevan demasiado tiempo en un estado intermedio.

## 6. Modelo de dominio y datos

Cada servicio tiene su propia base de datos PostgreSQL y su usuario. En local comparten instancia para ahorrar memoria, pero ninguno puede leer la base de otro.

### account-service

| Tabla | Contenido |
|---|---|
| `account` | Número, propietario, tipo (`CUSTOMER`, `SYSTEM`), moneda, estado, saldo contable y saldo retenido |
| `ledger_transaction` | Operación contable, única por `transferId` y tipo |
| `ledger_entry` | Asientos inmutables de débito y crédito |
| `fund_hold` | Reservas: `ACTIVE`, `CAPTURED`, `RELEASED` |
| `inbox_message`, `outbox_message` | Deduplicación de entrada y publicación fiable |

- **Partida doble:** cada operación genera asientos que suman cero. Un error se corrige con un asiento inverso, nunca editando. El extracto y la auditoría salen de estos datos.
- **Cuentas de sistema:** `CLEARING` recibe el dinero que sale a otros bancos. `FUNDING` es el origen de los depósitos de demostración, para que tampoco ellos creen dinero de la nada.
- **Concurrencia:** se bloquean las filas de las cuentas con `SELECT ... FOR UPDATE`, siempre ordenadas por identificador para evitar interbloqueos. Una restricción `CHECK` impide un disponible negativo como última defensa.
- **Cuentas de sistema sin saldo materializado:** su saldo se calcula sumando asientos. Si se actualizara su fila en cada operación, todas las transferencias interbancarias competirían por el mismo bloqueo.
- **Acceso a datos:** JPA para escribir los agregados y SQL con `JdbcClient` para las lecturas y las sentencias propias de PostgreSQL. El esquema lo gestiona solo Flyway. Ver el [ADR 0013](adr/0013-jpa-para-escrituras-y-sql-para-lecturas.md).

### transfer-service

`transfer`, `idempotency_record`, `inbox_message`, `outbox_message` y, desde la fase 4, `payment_instruction` y `manual_review_audit_event`.

- **La transferencia guarda el destino enmascarado** (`destination_account_number_masked`), nunca el número completo ([ADR 0015](adr/0015-exposicion-minima-del-numero-de-cuenta.md)).
- **El número externo completo de una interbancaria** vive en `payment_instruction` solo mientras el pago está en curso, y se borra cuando la red da una respuesta definitiva ([ADR 0024](adr/0024-instruccion-de-pago-interbancario.md)). La fila guarda también el `traceparent` de la petición original, para que el despacho y la conciliación continúen la misma traza.
- **Restricciones de estado en la base de datos:** `completed_at` existe si y solo si la transferencia está en un estado final, y `rejection_reason` si y solo si está `RELEASING` o `REJECTED`. Una interna solo puede estar en `PENDING`, `COMPLETED` o `REJECTED`, y el código de banco destino existe si y solo si es interbancaria y no es el de NoviceBank.
- **`status_changed_at`** guarda cuándo cambió el estado por última vez. El vigilante de transferencias atascadas mide con él el tiempo en el estado actual, no desde la creación.
- **Despacho y conciliación de la interbancaria:** `next_network_attempt_at` marca cuándo toca el siguiente envío (`FUNDS_RESERVED`) o la siguiente consulta (`CONFIRMATION_UNKNOWN`), y existe solo en esos dos estados. El despachador y el conciliador la usan también como plazo de reclamo con `FOR UPDATE SKIP LOCKED`. `reconciliation_deadline`, `network_queries`, `last_network_query_at` y `last_network_answer` guardan la conciliación y se conservan para la revisión manual (UC-09).
- **Resolución manual:** `resolved_by`, `resolution_decision`, `resolution_note` y `resolved_at` guardan la decisión del operador. Una restricción `CHECK` exige que existan todas o ninguna, solo en interbancarias y coherentes con el estado (`CONFIRM` con `CAPTURING` o `COMPLETED`, `DISCARD` con `RELEASING` o `REJECTED`). `manual_review_audit_event` registra cada intento de resolución sin clave foránea ni purga, y nunca guarda la nota ([ADR 0025](adr/0025-auditoria-de-la-resolucion-manual.md)).
- **La validación previa ocurre fuera de la transacción**, para no retener una conexión a la base de datos mientras se espera a account-service.

### Dinero

Value object `Money` con `BigDecimal` y moneda ISO 4217, `NUMERIC(19,4)` en la base de datos y cadena de texto en JSON. Nunca `double`. Cada cuenta tiene una moneda y solo se transfiere entre cuentas de la misma.

## 7. Idempotencia y entrega de mensajes

Hay tres lugares donde una orden puede repetirse y cada uno necesita su propia protección:

| Origen del duplicado | Protección |
|---|---|
| El cliente repite el `POST` | `Idempotency-Key` única por usuario y operación, con huella del contenido |
| Kafka entrega dos veces | Tabla inbox, en la misma transacción que el cambio de negocio |
| Repetimos la llamada a la red externa | `transferId` como referencia única en el tercero |

La cabecera `Idempotency-Key` es obligatoria en todos los `POST` que ejecutan una orden (abrir cuenta, depósito, transferencia y resolución de una revisión manual). Su ámbito es el `sub` de quien llama, sea cliente u operador. Su contrato completo está en [`api/convenciones.md`](api/convenciones.md#cabecera-idempotency-key). La implementación, en una sola transacción con la operación, está en el [ADR 0012](adr/0012-idempotencia-en-la-capa-de-aplicacion.md).

La garantía la da una restricción única en la base de datos. Consultar primero e insertar después dejaría una ventana en la que dos peticiones simultáneas pasan a la vez.

**Transactional Outbox:** guardar en la base de datos y publicar en Kafka son dos sistemas sin transacción común. Si el proceso muere entre ambos pasos, se pierde la orden. Por eso el mensaje se guarda en `outbox_message` dentro de la misma transacción y un proceso lo publica después. Se usa sondeo con `FOR UPDATE SKIP LOCKED`; Debezium añadiría infraestructura que la v1 no necesita.

El resultado es entrega **al menos una vez** con **efecto único**. No se afirma *exactly-once*.

## 8. Resiliencia

| Llamada | Timeout de respuesta | Reintentos | Circuit breaker | Al fallar |
|---|---|---|---|---|
| transfer → account (consulta) | 1 s | 1, en otra instancia | Sí, por fuera del reintento | Se acepta como `PENDING` |
| transfer → red externa (envío) | 3 s | 2, misma referencia, solo con conexión rechazada, timeout de conexión o `5xx` | Sí, más bulkhead | Timeout: `CONFIRMATION_UNKNOWN`. Circuito abierto: sigue en `FUNDS_RESERVED` y se reintenta luego |
| transfer → red externa (conciliación) | 2 s | Los de la propia conciliación | Sí | Siguiente ciclo |
| gateway → servicios | 5 s | 1, solo `GET` con conexión rechazada | No | Timeout: `504`. Sin instancia o conexión rechazada: `503` |

Los timeouts de conexión son de 500 ms (transfer → account) y 1 s (gateway). Las pruebas de carga de la fase 5 confirmaron todos los timeouts: con el sistema saturado, la petición más lenta tardó 825 ms y no hubo ningún `504` ([pruebas de carga](pruebas-de-carga.md)).

| Circuit breaker | Ventana | Mínimo de llamadas | Umbral de fallos | Espera en `OPEN` | Llamadas de prueba en `HALF_OPEN` |
|---|---|---|---|---|---|
| `accountService` | 10 llamadas | 5 | 50 % | 10 s | 2 |
| `clearingNetwork` | 20 llamadas | 5 | 50 % | 10 s | 5 |

El circuito de la red externa tiene una ventana y una prueba de reapertura más grandes. Con su volumen de llamadas y un pequeño porcentaje de respuestas perdidas, una ventana de 10 se abría sin que la red estuviera caída. En una caída completa medida, se abrió en 2 s y volvió a `CLOSED` 3 s después de que la red se recuperara.

**Llamadas a la red externa en segundo plano:** el envío y la conciliación mantienen hasta 15 y 5 llamadas en curso (las 20 del bulkhead) y no esperan a que termine un lote para reclamar más. Cada tarea programada de transfer-service tiene su propio hilo, así que una red lenta no frena el outbox ni las transferencias internas ([ADR 0029](adr/0029-planificador-por-tarea-y-llamadas-en-curso-a-la-red.md)).

- **Un solo responsable de reintentar.** Si reintentan el gateway, el cliente HTTP y el servicio, un fallo se multiplica por todos ellos. El gateway solo reintenta lo que con seguridad no llegó a ningún servicio ([ADR 0020](adr/0020-reintento-en-el-gateway-solo-ante-conexion-rechazada.md)).
- **Solo se reintentan fallos transitorios**, con backoff exponencial y jitter. Un `4xx` de validación no se reintenta.
- **El circuit breaker envuelve al reintento.** Hay un circuito por servicio, pero el balanceador reparte entre instancias. Así, una instancia caída de dos no abre el circuito si el reintento rescata la petición en la otra ([ADR 0006](adr/0006-resilience4j-para-llamadas-http.md)).
- **Resilience4j y no el `@Retryable` nativo de Spring Framework 7:** el nativo cubre reintentos y límite de concurrencia, pero no circuit breaker. Usar una sola librería para las llamadas HTTP mantiene clara la composición entre patrones. En los consumidores Kafka se usa el manejo de errores de Spring Kafka.

### Caída de una instancia

Medido en la fase 3 con una de las dos instancias de account-service terminada de golpe:

| Qué | Cuánto dura | Qué lo cubre |
|---|---|---|
| Eureka sigue anunciando la instancia muerta | Entre 15 y 25 s | Reintento de `GET` en el gateway y reintento de la validación previa. Los `POST` que caen en ella reciben `503` y se pueden repetir con la misma `Idempotency-Key` |
| Una instancia nueva aparece disponible | Unos 5 s después de estar lista | Se registra como `STARTING` y solo pasa a `UP` cuando su salud lo indica |
| Kafka reasigna las particiones de la instancia muerta | Unos 15 s (`session.timeout.ms`, [ADR 0021](adr/0021-deteccion-de-consumidores-kafka-caidos.md)) | Las órdenes esperan en su partición: se retrasan, no se pierden |

## 9. Seguridad

- **Keycloak** emite los tokens mediante OpenID Connect. El flujo es Authorization Code con PKCE.
- **Cada servicio es un resource server** y valida firma, emisor, audiencia y expiración. El gateway también valida, pero no es la única barrera.
- **El gateway limpia la entrada:** elimina las cabeceras de identidad que envíe el cliente, sustituye las `X-Forwarded-*` por los valores reales de la conexión, no expone la validación previa ni el Actuator salvo `health` e `info`, y mantiene CORS cerrado salvo los orígenes configurados ([ADR 0019](adr/0019-responsabilidades-del-gateway-en-el-borde.md)).
- **Autorización por propietario** dentro del servicio: pedir una cuenta ajena devuelve `404`, para no revelar que existe.
- **Roles:** `CUSTOMER` opera sus cuentas y `OPERATOR` resuelve las transferencias en `MANUAL_REVIEW`. Los roles los comprueba cada servicio: en transfer-service, `/api/*/manual-reviews/**` exige `OPERATOR` y el resto de la API exige `CUSTOMER`, así que un operador tampoco puede consultar las transferencias de los clientes.
- **Cuentas de servicio:** `notification-service` consulta los correos de los clientes en Keycloak con *client credentials* y solo el rol `view-users`. Los correos nunca viajan por Kafka ni aparecen en logs ([ADR 0022](adr/0022-avisos-por-correo-con-mailpit.md)).
- **Validación previa:** `transfer-service` reenvía el token del usuario, así `account-service` aplica sus propias reglas. De la cuenta destino solo se informa si puede recibir: una cuenta congelada o cerrada se presenta igual que una inexistente.
- **Número de cuenta con exposición mínima:** nunca en URLs ni completo en logs o trazas, y enmascarado en toda respuesta que no sea la de las cuentas del propio cliente ([ADR 0015](adr/0015-exposicion-minima-del-numero-de-cuenta.md)).
- **Errores** con Problem Details (RFC 9457), sin trazas ni detalles internos.
- Sin secretos en el repositorio. Las credenciales locales se generan a partir de un `.env.example`.

## 10. Estructura del código

Monorepo Maven, con un módulo y una imagen Docker por servicio. Cada módulo de servicio tiene su propio `Dockerfile` ([ADR 0030](adr/0030-imagenes-docker-y-sistema-completo-en-compose.md)).

```text
novicebank/
├── compose.yaml               infraestructura local y, con el perfil `app`, los servicios
├── docs/                      arquitectura, ADR y casos de uso
├── contracts/                 JSON Schema de los mensajes
├── infrastructure/            configuración de PostgreSQL, Kafka, Keycloak y Grafana, y scripts
├── architecture-rules/        reglas de ArchUnit compartidas
├── discovery-server/
├── api-gateway/
├── account-service/
├── transfer-service/
├── notification-service/      avisos por correo
├── clearing-network-simulator/ red interbancaria simulada
├── e2e-tests/                 pruebas de punta a punta con los jars empaquetados
└── load-tests/                pruebas de carga con Gatling (perfil `load`)
```

Cada módulo se crea en la fase en la que empieza a usarse.

Los servicios **no comparten clases de dominio ni DTO**: eso los obligaría a desplegarse juntos. Cada uno define los mensajes que usa y las pruebas los contrastan con `contracts/`. Solo se comparte código técnico cuando la duplicación lo justifica. El primer caso es `architecture-rules`: las mismas reglas de ArchUnit las usan los dos servicios hexagonales y tienen pruebas propias que demuestran que detectan las violaciones.

### Arquitectura hexagonal

```text
com.novicebank.transfer
├── domain/            agregados, value objects y reglas, Java puro
├── application/
│   ├── port/in/       casos de uso que ofrece el servicio
│   ├── port/out/      lo que necesita del exterior
│   └── service/       implementación y límites transaccionales
└── infrastructure/
    ├── in/            REST, consumidores Kafka, tareas programadas
    ├── out/           JPA, outbox, clientes HTTP
    └── config/
```

- `domain` no depende de Spring ni de JPA. `application` no conoce `infrastructure`. **ArchUnit** hace fallar el build si se incumple.
- Se aplica en `account-service` y `transfer-service`, que tienen reglas que proteger. `notification-service`, el gateway y el simulador usan una estructura por capas simple: ahí la hexagonal solo añadiría archivos.

## 11. Stack, pruebas y plan

### Stack

| Área | Elección |
|---|---|
| Base | Java 21, Spring Boot 4.2.0, Spring Cloud 2026.0.0, Maven Wrapper |
| Gateway | Spring Cloud Gateway Server Web MVC con virtual threads |
| Descubrimiento y balanceo | Eureka y Spring Cloud LoadBalancer |
| Resiliencia | Resilience4j 2.4.0, módulo `resilience4j-spring-boot4` (gestionado por Spring Cloud) |
| Datos | PostgreSQL, Spring Data JPA, Flyway |
| Mensajería | Kafka en modo KRaft, Spring Kafka |
| Identidad | Keycloak |
| Correo | `spring-boot-starter-mail`, con Mailpit en local |
| API | springdoc-openapi 3.3.0 |
| Observabilidad | OpenTelemetry, Micrometer, Grafana con Prometheus, Loki y Tempo. Trazas, métricas y logs por OTLP, y dashboards versionados en `infrastructure/grafana/` ([ADR 0027](adr/0027-logs-en-loki-y-dashboards-como-codigo.md)) |
| Pruebas | JUnit, Testcontainers, ArchUnit |
| Contenedores | Docker con un `Dockerfile` multi-stage por servicio sobre Eclipse Temurin 21 y Docker Compose ([ADR 0030](adr/0030-imagenes-docker-y-sistema-completo-en-compose.md)) |

- **Gateway Web MVC y no WebFlux:** todo el proyecto queda con un único modelo de programación bloqueante, más fácil de aprender y depurar. Los virtual threads cubren la concurrencia que se necesita aquí.
- **Sin Config Server:** con pocos servicios, las variables de entorno bastan y se evita otra pieza que debe estar viva al arrancar.
- **Eureka y no el descubrimiento de un orquestador:** con Docker Compose no hay otro mecanismo de descubrimiento ni de balanceo en el cliente, y Eureka los deja a la vista. Quien lleve el sistema a Kubernetes debería desactivarlo y usar los Services del clúster.

### Pruebas

- **Dominio:** unitarias, sin Spring. Son la mayoría.
- **Adaptadores:** PostgreSQL y Kafka reales con Testcontainers; la red externa con un stub sobre el `HttpServer` del JDK.
- **Gateway:** contra servidores HTTP reales que hacen de servicios y con tokens firmados en la propia prueba. Cubren rutas, autenticación, cabeceras, CORS, timeouts, caída de instancias y el reintento.
- **Contratos:** cada servicio valida contra los JSON Schema de `contracts/` los mensajes que publica y los que recibe en sus pruebas ([ADR 0017](adr/0017-contratos-de-mensajes-y-pruebas-de-punta-a-punta.md)).
- **Extremo a extremo:** pocas, sobre los flujos de la sección 5. El módulo `e2e-tests` ejecuta los jars empaquetados contra PostgreSQL, Kafka, Keycloak y Mailpit en Testcontainers: discovery-server, dos instancias de account-service, transfer-service, notification-service, el gateway, por el que entran todas las peticiones, y el simulador de la red de compensación. Puede detener un servicio, pausar Kafka o el servidor de correo, o provocar caídas y fallos aleatorios en la red. Los correos se comprueban con la API HTTP de Mailpit, buscando la referencia de la transferencia.
- **Contenedores:** CI construye las imágenes, levanta el sistema completo con Docker Compose y ejecuta `app-smoke-test.sh`, que envía una transferencia interna por el gateway y busca su correo en Mailpit.
- **Las que demuestran el diseño:**
  - 1.000 transferencias concurrentes cruzadas terminan con suma cero y ningún saldo negativo (fase 2, `e2e-tests`).
  - 50 peticiones simultáneas con la misma clave crean una sola transferencia (fase 2, `e2e-tests`).
  - Con `account-service` detenido, una transferencia aceptada se completa cuando vuelve (fase 2, `e2e-tests`).
  - Con una instancia de `account-service` muerta y aún anunciada en Eureka, todas las consultas por el gateway responden y las validaciones previas reciben su respuesta real, con el circuito cerrado (fase 3, `e2e-tests`).
  - Si la red procesa el pago y pierde la respuesta, la conciliación lo completa sin duplicarlo (fase 4, `e2e-tests`).
  - Con la red fallando, demorándose y perdiendo respuestas al azar, 200 transferencias interbancarias terminan con un único pago aceptado cada una, suma cero en los asientos y ningún saldo disponible negativo (fase 4, `e2e-tests`).

### Fases

Cada fase termina en algo que funciona y se puede mostrar.

| Fase | Entrega | Qué se aprende |
|---|---|---|
| **0. Cimientos** | Monorepo, Docker Compose, CI y reglas de ArchUnit | Base profesional |
| **1. Cuentas** | Abrir cuenta, depósito de demostración, saldo y extracto, con JWT | Hexagonal, libro mayor, OAuth2, idempotencia HTTP |
| **2. Transferencia interna** | Flujo 5.1 completo con validación previa simple y trazas distribuidas | Kafka, outbox, inbox, concurrencia |
| **3. Borde** | Gateway, Eureka, dos instancias de cuentas, balanceo y circuit breaker en la validación previa | Enrutado, balanceo, circuit breaker |
| **4. Interbancaria** | Simulador y flujo 5.2 completo | Saga, compensación, conciliación |
| **5. Operación** | Avisos por correo, límite de peticiones, dashboards y pruebas de carga | Observabilidad y fallos provocados |
| **6. Contenedores** | Imagen Docker de cada servicio y el sistema completo con Docker Compose | Dockerfile multi-stage, capas, imágenes sin privilegios, healthchecks y orden de arranque |

Las trazas entran en la fase 2 porque depurar un flujo asíncrono sin ellas es ir a ciegas. El contexto de traza se guarda en el outbox para no perderlo entre la petición y la publicación.

### Casos de uso

La especificación detallada está en [`casos-de-uso/`](casos-de-uso/README.md). Los diez casos de uso están especificados; UC-07 a UC-10 se escribieron al cerrar la fase 3.

| ID | Caso de uso | Fase |
|---|---|---|
| UC-01 | Abrir una cuenta | 1 |
| UC-02 | Recibir un depósito de demostración | 1 |
| UC-03 | Consultar cuentas y saldo | 1 |
| UC-04 | Consultar el extracto paginado | 1 |
| UC-05 | Transferir a otra cuenta de NoviceBank | 2 |
| UC-06 | Consultar una transferencia y el historial | 2 |
| UC-07 | Transferir a otro banco | 4 |
| UC-08 | Conciliar una transferencia sin confirmar | 4 |
| UC-09 | Resolver una transferencia en revisión manual | 4 |
| UC-10 | Avisar por correo de las transferencias | 5 |

## 12. Decisiones confirmadas

| # | Decisión | Elección | Motivo |
|---|---|---|---|
| D1 | Alcance de la v1 | Fases 0 a 6, con transferencia interbancaria y el sistema en contenedores. Sin Kubernetes ni AWS | Sin la interbancaria, la saga y buena parte de la resiliencia pierden su motivo. Todo se ejecuta gratis en un portátil |
| D2 | Identidad | Keycloak | Estándar, realista y sin código de autenticación propio |
| D3 | Versiones | Spring Boot 4.2.0 con Spring Cloud 2026.0.0 | Ver la nota siguiente |
| D4 | Idioma | Código en inglés, documentación en español, README en ambos idiomas | |
| D5 | Uso del repositorio | Proyecto terminado y documentado, con una etiqueta Git por fase | Permite seguir la evolución del diseño paso a paso |

**Nota sobre D3.** Se valoró Boot 4.1.3 con Spring Cloud 2025.1.5 por tener más rodaje, pero se descartó. El starter de circuit breaker de esa línea (`spring-cloud-circuitbreaker-resilience4j` 5.0.3) trae Resilience4j 2.3.0 con su módulo `resilience4j-spring-boot3`, pensado para Boot 3. Habría que forzar versiones a mano, justo el tipo de error que se quería evitar. En la línea 4.2 (circuit breaker 5.1.0), Spring Cloud gestiona `resilience4j-spring-boot4` 2.4.0 de forma nativa. Además, Boot 4.2 tendrá soporte durante más tiempo y sus parches se aplicarán sin cambios en el código.

Estas decisiones y las principales de diseño están registradas como [ADR](adr/README.md).
