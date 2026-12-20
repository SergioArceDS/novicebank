# UC-05: Transferir a otra cuenta de NoviceBank

| | |
|---|---|
| **Actor** | Cliente |
| **Fase** | 2 (la fase 3 añade balanceo y circuit breaker a la validación previa) |
| **Servicios** | transfer-service (orquesta) y account-service (ejecuta) |
| **Endpoints** | `POST /api/v1/transfers` en transfer-service y `POST /api/v1/transfer-eligibility-checks` en account-service |
| **Mensajes** | `PostInternalTransfer`, `InternalTransferPosted`, `LedgerCommandRejected` |

## Objetivo

El cliente envía dinero desde una de sus cuentas a cualquier cuenta de NoviceBank, propia o ajena, indicando el número de cuenta destino. Es el caso de uso central: reúne idempotencia, mensajería fiable y control de concurrencia.

## Precondiciones

- El cliente tiene sesión iniciada con el rol `CUSTOMER`.
- La cuenta de origen es suya.

## Flujo principal

1. El cliente envía la orden con una `Idempotency-Key`.
2. `transfer-service` valida el formato. Si la clave ya se usó con el mismo contenido, devuelve la respuesta original.
3. `transfer-service` pide a `account-service` una **validación previa**, reenviando el token del cliente.
4. Si la validación previa rechaza la orden, responde `422` y no crea nada.
5. En una sola transacción, `transfer-service` guarda la clave de idempotencia, la transferencia en `PENDING` y el mensaje `PostInternalTransfer` en el outbox.
6. Responde `202 Accepted` con la transferencia y su `Location`.
7. El publicador del outbox envía `PostInternalTransfer` a `ledger.commands.v1`.
8. `account-service` repite todas las validaciones (la previa no es una garantía), bloquea las dos cuentas, registra el asiento, actualiza los saldos y guarda `InternalTransferPosted` en su outbox. Todo en una transacción.
9. `transfer-service` consume el evento y marca la transferencia como `COMPLETED`.
10. El cliente consulta el resultado (UC-06).

### Flujos alternativos

- **8a. La validación definitiva falla** (por ejemplo, el saldo se gastó entre el paso 3 y el 8): `account-service` publica `LedgerCommandRejected` con el motivo, y `transfer-service` marca la transferencia como `REJECTED`.
- **3a. `account-service` no responde a tiempo:** la transferencia **se acepta igualmente** como `PENDING`. La validación del paso 8 es la que decide, así que aceptar no pone dinero en riesgo. En el peor caso, el cliente ve un rechazo unos segundos después en lugar de inmediatamente.
- **8b. `account-service` está caído:** el mensaje espera en Kafka y se procesa cuando vuelve. La transferencia sigue `PENDING` mientras tanto.

## Requisitos

### transfer-service

| ID | Requisito (EARS) |
|---|---|
| RF-05.1 | Cuando un cliente envíe una orden válida, el sistema debe guardar en una sola transacción la clave de idempotencia, la transferencia en `PENDING` y el mensaje `PostInternalTransfer`, y responder `202` con `Location`. |
| RF-05.2 | Si el importe no es positivo, tiene más de dos decimales o el concepto supera 140 caracteres, el sistema debe responder `VALIDATION_FAILED`. |
| RF-05.3 | Si el número de cuenta destino no tiene 12 dígitos o su dígito de control no es válido, el sistema debe responder `VALIDATION_FAILED` sin consultar a account-service. |
| RF-05.4 | Si el importe supera 10.000,00, el sistema debe rechazar la orden con `TRANSFER_AMOUNT_LIMIT_EXCEEDED`. |
| RF-05.5 | Cuando la validación previa devuelva un motivo de rechazo, el sistema debe responder `422` con ese motivo como `code`, sin crear la transferencia ni consumir la clave. |
| RF-05.6 | Si la validación previa no responde en 1 s o falla por un error técnico, el sistema debe aceptar la orden como `PENDING` y registrar el fallo en logs y métricas. |
| RF-05.7 | Cuando reciba `InternalTransferPosted`, el sistema debe pasar la transferencia de `PENDING` a `COMPLETED` y guardar la fecha de finalización. |
| RF-05.8 | Cuando reciba `LedgerCommandRejected`, el sistema debe pasar la transferencia de `PENDING` a `REJECTED` y guardar el motivo. |
| RF-05.9 | Si recibe un evento para una transferencia que ya está en estado final, el sistema debe ignorarlo sin error y registrarlo en el log. |
| RF-05.10 | Mientras una transferencia siga en `PENDING` más de 5 minutos, el sistema debe registrar una alerta y contarla en la métrica `transfers.stuck`. |
| RF-05.19 | El sistema debe devolver el número de la cuenta destino enmascarado (`********8559`) en todas sus respuestas, y nunca debe registrarlo completo en logs ni en trazas. |

### account-service

| ID | Requisito (EARS) |
|---|---|
| RF-05.11 | Cuando reciba una petición en `transfer-eligibility-checks`, el sistema debe comprobar, sin modificar nada, que la cuenta de origen pertenece al cliente y está activa, que la de destino existe y está activa, que son distintas, que comparten moneda y que el saldo disponible cubre el importe. |
| RF-05.20 | Si la cuenta destino existe pero no está activa, el sistema debe responder `DESTINATION_ACCOUNT_NOT_FOUND`, igual que si no existiera, para no revelar el estado de una cuenta ajena. |
| RF-05.12 | Cuando reciba `PostInternalTransfer`, el sistema debe repetir todas las comprobaciones de RF-05.11, usando el `initiatorId` del mensaje como propietario esperado de la cuenta de origen. |
| RF-05.13 | Si las comprobaciones pasan, el sistema debe registrar en una sola transacción un débito `TRANSFER_OUT` en origen, un crédito `TRANSFER_IN` en destino, los nuevos saldos, el `messageId` en la inbox y `InternalTransferPosted` en el outbox. |
| RF-05.14 | Si alguna comprobación falla, el sistema debe guardar en una sola transacción el `messageId` en la inbox y `LedgerCommandRejected` con el motivo en el outbox. |
| RF-05.15 | Cuando reciba un mensaje cuyo `messageId` ya está en la inbox, el sistema debe descartarlo sin efectos. |
| RF-05.16 | El sistema debe bloquear las dos cuentas en orden ascendente de identificador, para evitar interbloqueos entre transferencias cruzadas. |
| RF-05.17 | El sistema nunca debe dejar el saldo disponible de una cuenta de cliente por debajo de cero. Una restricción de la base de datos lo garantiza como última defensa. |
| RF-05.18 | Si un mensaje falla por un error técnico, el sistema debe reintentarlo con backoff exponencial. Al agotar los reintentos, debe enviarlo al DLT `ledger.commands.v1-dlt`. Un rechazo de negocio nunca va al DLT. |

### Motivos de rechazo

Se devuelven como `code` en el `422` de la validación previa y como `reason` en el evento `LedgerCommandRejected`:

| Motivo | Causa |
|---|---|
| `SOURCE_ACCOUNT_NOT_FOUND` | La cuenta de origen no existe o no es del cliente |
| `DESTINATION_ACCOUNT_NOT_FOUND` | No existe una cuenta activa con ese número. No se distingue entre inexistente, congelada o cerrada |
| `ACCOUNT_NOT_ACTIVE` | La cuenta de origen no está activa |
| `SAME_ACCOUNT` | Origen y destino son la misma cuenta |
| `CURRENCY_MISMATCH` | Las cuentas no tienen la misma moneda, o la orden usa otra moneda |
| `INSUFFICIENT_FUNDS` | El saldo disponible no cubre el importe |

## API

### Crear transferencia (transfer-service)

```http
POST /api/v1/transfers
Authorization: Bearer <token>
Idempotency-Key: 3c2b1a09-8f7e-4d6c-9b5a-4e3d2c1b0a98
Content-Type: application/json

{
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationAccountNumber": "731904628559",
  "amount": "150.00",
  "currency": "USD",
  "description": "Dinner"
}
```

```http
HTTP/1.1 202 Accepted
Location: /api/v1/transfers/7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910
Content-Type: application/json

{
  "id": "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910",
  "type": "INTERNAL",
  "status": "PENDING",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationAccountNumber": "********8559",
  "amount": "150.00",
  "currency": "USD",
  "description": "Dinner",
  "createdAt": "2026-12-14T16:02:10Z"
}
```

### Validación previa (account-service)

```http
POST /api/v1/transfer-eligibility-checks
Authorization: Bearer <token del cliente>
Content-Type: application/json

{
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationAccountNumber": "731904628559",
  "amount": "150.00",
  "currency": "USD"
}
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{ "eligible": true }
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{ "eligible": false, "reason": "INSUFFICIENT_FUNDS" }
```

- **Es un `POST` aunque no modifique nada.** Un `GET` obligaría a poner el número de cuenta en la URL, y las URLs acaban en los logs de acceso, en los proxies y en los atributos de las trazas. El recurso es una comprobación (`checks`) que no se guarda, y se puede reintentar sin riesgo porque no tiene efectos.
- **No lleva `Idempotency-Key`**, porque no ejecuta ninguna orden.
- Una respuesta con `eligible: false` es un `200`: la consulta funcionó, y su resultado es "no".
- **Nunca revela el nombre, el saldo ni el estado del destinatario.** Solo informa de si la cuenta puede recibir.

## Errores de `POST /api/v1/transfers`

| HTTP | `code` | Causa |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Formato de campos, importe o número de cuenta inválido |
| 422 | `TRANSFER_AMOUNT_LIMIT_EXCEEDED` | El importe supera 10.000,00 |
| 422 | Un motivo de rechazo | Lo detectó la validación previa |

Más los comunes: `401`, `403`, los de idempotencia y `500`.

## Criterios de aceptación

```gherkin
Escenario: CA-05.1 Transferencia correcta
  Dado que alice tiene una cuenta USD con 1000.00 y bob una cuenta USD con 0.00
  Cuando alice transfiere 150.00 USD a la cuenta de bob
  Entonces recibe 202 con status PENDING y una cabecera Location
  Y en menos de 2 s la transferencia está COMPLETED
  Y alice tiene 850.00 y bob 150.00
  Y la suma de los asientos de esa operación es cero

Escenario: CA-05.2 Saldo insuficiente detectado en la validación previa
  Dado que alice tiene 100.00
  Cuando transfiere 150.00
  Entonces recibe 422 con code INSUFFICIENT_FUNDS
  Y no se crea ninguna transferencia

Escenario: CA-05.3 Saldo gastado entre la validación previa y la ejecución
  Dado que alice tiene 150.00
  Y una transferencia de 150.00 superó la validación previa
  Y otra operación deja la cuenta en 0.00 antes de que se ejecute
  Cuando account-service procesa la orden
  Entonces la transferencia pasa a REJECTED con motivo INSUFFICIENT_FUNDS
  Y ningún saldo cambia

Escenario: CA-05.4 Concurrencia con fondos limitados
  Dado que alice tiene 1000.00
  Cuando envía 20 transferencias simultáneas de 100.00, cada una con una clave distinta
  Entonces exactamente 10 terminan COMPLETED
  Y cada una de las otras 10 recibe 422 con INSUFFICIENT_FUNDS o termina REJECTED con ese motivo
  Y alice tiene 0.00

Escenario: CA-05.5 Transferencias cruzadas sin interbloqueos
  Dado que alice y bob tienen 1000.00 cada uno
  Cuando se envían a la vez 500 transferencias de alice a bob y 500 de bob a alice, de 1.00 cada una
  Entonces las 1000 terminan COMPLETED
  Y alice y bob tienen 1000.00 cada uno

Escenario: CA-05.6 Reintento del cliente
  Dado que alice creó una transferencia con la clave K
  Cuando repite la misma petición con la clave K
  Entonces recibe 202 con la misma transferencia y Idempotent-Replayed: true
  Y el dinero se mueve una sola vez

Escenario: CA-05.7 Mensaje duplicado en Kafka
  Dado que PostInternalTransfer se entrega dos veces a account-service
  Cuando se procesan ambas entregas
  Entonces el asiento se registra una sola vez

Escenario: CA-05.8 account-service caído
  Dado que account-service está detenido
  Cuando alice crea una transferencia válida
  Entonces recibe 202 con status PENDING
  Y cuando account-service vuelve a arrancar la transferencia termina COMPLETED

Escenario: CA-05.9 Caída antes de publicar
  Dado que transfer-service guarda una transferencia y se detiene antes de publicar el mensaje
  Cuando vuelve a arrancar
  Entonces el mensaje se publica desde el outbox y la transferencia termina COMPLETED

Escenario: CA-05.10 Cuenta de origen ajena
  Cuando alice intenta transferir desde una cuenta de bob
  Entonces recibe 422 con code SOURCE_ACCOUNT_NOT_FOUND

Escenario: CA-05.11 Propiedad verificada también en la ejecución
  Dado que la validación previa no estuvo disponible y una orden con origen ajeno quedó PENDING
  Cuando account-service la procesa
  Entonces la transferencia pasa a REJECTED con motivo SOURCE_ACCOUNT_NOT_FOUND

Escenario: CA-05.12 Número de cuenta con dígito de control inválido
  Cuando alice transfiere a "731904628558"
  Entonces recibe 400 con code VALIDATION_FAILED
  Y transfer-service no consulta a account-service

Escenario: CA-05.13 Mensaje que no se puede procesar
  Dado que llega a ledger.commands.v1 un mensaje que no se puede deserializar
  Cuando account-service lo consume
  Entonces lo envía a ledger.commands.v1-dlt sin reintentarlo
  Y sigue procesando los mensajes siguientes

Escenario: CA-05.14 Cuenta destino congelada
  Dado que la cuenta de bob está FROZEN
  Cuando alice transfiere a la cuenta de bob
  Entonces recibe 422 con code DESTINATION_ACCOUNT_NOT_FOUND

Escenario: CA-05.15 Número de destino enmascarado
  Cuando alice crea una transferencia a "731904628559"
  Entonces la respuesta 202 contiene destinationAccountNumber "********8559"
  Y el número completo no aparece en los logs de ninguno de los dos servicios
```

## Requisitos no funcionales

- Las pruebas CA-05.4 y CA-05.5 se ejecutan contra PostgreSQL y Kafka reales con Testcontainers. H2 no reproduce el comportamiento de los bloqueos.
- Toda la operación, desde el `POST` hasta el evento final, aparece como una sola traza distribuida.
- Los logs identifican la transferencia por su `transferId`, nunca por números de cuenta completos.

## Notas técnicas

- La validación previa usa `RestClient` con timeout de conexión de 500 ms y de respuesta de 1 s, sin circuit breaker en la fase 2. La fase 3 cambia la URL fija por `lb://account-service` y añade Resilience4j, sin cambiar el comportamiento de RF-05.6.
- Para evitar interbloqueos, account-service bloquea con `SELECT ... FOR UPDATE` ordenado por identificador.
- El acuse del mensaje (commit del offset) se hace después de confirmar la transacción de la base de datos. Si el proceso cae entre ambos pasos, la entrega se repite y la inbox descarta el duplicado.
- `transfer.events.v1` y su consumidor se incorporan en la fase 5, con `notification-service`.
- La fase 4 añade a la petición el campo opcional `type` ([UC-07](UC-07-transferencia-interbancaria.md)). Sin él, la orden sigue siendo interna y este contrato no cambia.

## Seguridad del número de cuenta

Un número de cuenta no es una credencial como el de una tarjeta: el cliente lo comparte para recibir dinero. Aun así, es un dato financiero personal y se expone lo mínimo ([ADR 0015](../adr/0015-exposicion-minima-del-numero-de-cuenta.md)):

- **Nunca en la URL.** Por eso la validación previa es un `POST`.
- **Enmascarado en las respuestas** de transferencias, igual que la contraparte en el extracto.
- **Completo solo donde es imprescindible:** en el cuerpo de la orden del cliente, en la validación previa y en el mensaje `PostInternalTransfer`, porque account-service lo necesita para encontrar la cuenta destino aunque la validación previa no haya respondido. Es tráfico interno: en producción se protege con TLS y ACL en Kafka (fase 6).
- **Enumeración de cuentas.** La validación previa permite probar números y saber cuáles admiten transferencias. Se mitiga con el dígito de control (un número inventado casi nunca es válido), con no revelar nada más que "puede recibir" y con el límite de 10 transferencias por minuto y usuario en el gateway ([ADR 0026](../adr/0026-limite-de-peticiones-por-usuario-en-el-gateway.md)).

## Tareas de implementación

### transfer-service

- [x] Agregado `Transfer` con su máquina de estados y pruebas unitarias de las transiciones válidas e inválidas.
- [x] Migraciones Flyway de `transfer`, `idempotency_record`, `inbox_message` y `outbox_message`.
- [x] Caso de uso `CreateTransferUseCase`, con la validación previa detrás de un puerto de salida y fuera de la transacción.
- [x] Publicador del outbox con `FOR UPDATE SKIP LOCKED` y propagación de la traza.
- [x] Consumidor de `ledger.events.v1` con inbox y DLT.
- [x] Vigilante de transferencias atascadas, con la métrica `transfers.stuck`.

### account-service

- [x] Endpoint `POST /api/v1/transfer-eligibility-checks`, con las reglas en `InternalTransferPolicy` para reutilizarlas al ejecutar la orden.
- [x] Consumidor de `ledger.commands.v1` con inbox, `DefaultErrorHandler` con reintentos exponenciales y DLT; los mensajes mal formados van a la DLT sin reintentos.
- [x] Caso de uso `PostInternalTransferUseCase` con bloqueo ordenado por id (`SELECT … FOR UPDATE ORDER BY id`).
- [x] Outbox y publicador de `ledger.events.v1` con `FOR UPDATE SKIP LOCKED`, que continúa la traza de la orden.

### Pruebas

- [x] Pruebas de integración y de punta a punta para CA-05.1 a CA-05.15:
  - **De punta a punta** (`e2e-tests`): CA-05.1 a CA-05.6 y CA-05.8 a CA-05.11, con la traza única y el escaneo de logs de CA-05.15.
  - **De integración:** CA-05.7 y CA-05.13 en account-service (`LedgerCommandsIT`); CA-05.12 en ambos servicios (`TransferEligibilityIT`, `CreateTransferIT`); CA-05.14 en account-service (`TransferEligibilityIT`); CA-05.15 en transfer-service (`CreateTransferIT`).
  - **Contratos:** los mensajes de ambos lados se validan contra `contracts/kafka/`.
