# UC-07: Transferir a otro banco

| | |
|---|---|
| **Actor** | Cliente |
| **Fase** | 4 |
| **Servicios** | transfer-service (orquesta la saga), account-service (reserva, captura y libera fondos) y clearing-network-simulator (red externa) |
| **Endpoints** | `POST /api/v1/transfers` en transfer-service, `POST /api/v1/transfer-eligibility-checks` en account-service y `POST /payments` en la red |
| **Mensajes** | `ReserveFunds`, `FundsReserved`, `CaptureFunds`, `FundsCaptured`, `ReleaseFunds`, `FundsReleased`, `LedgerCommandRejected` |

## Objetivo

El cliente envía dinero desde una de sus cuentas a una cuenta de otro banco. A diferencia de la transferencia interna, el destino no está en nuestra base de datos: lo gestiona un tercero lento, que falla y que no participa en nuestras transacciones. Por eso el movimiento se divide en pasos con compensación, una saga ([ADR 0002](../adr/0002-transferencia-interna-atomica-y-saga-interbancaria.md)).

Este caso de uso cubre el camino en el que la red responde. Cuando no lo hace, continúan UC-08 (conciliación) y UC-09 (revisión manual).

## Precondiciones

- El cliente tiene sesión iniciada con el rol `CUSTOMER`.
- La cuenta de origen es suya.

## Flujo principal

1. El cliente envía la orden con `type` `INTERBANK`, el código del banco destino, el número de cuenta en ese banco y una `Idempotency-Key`.
2. `transfer-service` valida el formato. Si la clave ya se usó con el mismo contenido, devuelve la respuesta original.
3. `transfer-service` pide a `account-service` una validación previa **solo de la cuenta de origen**: el destino no es nuestro y no se puede comprobar.
4. En una sola transacción, `transfer-service` guarda la clave, la transferencia `INTERBANK` en `PENDING` y el mensaje `ReserveFunds` en el outbox. Responde `202 Accepted`.
5. `account-service` repite las validaciones, crea una **reserva** (`fund_hold` en `ACTIVE`) que reduce el saldo disponible sin tocar el contable, y publica `FundsReserved`.
6. `transfer-service` pasa la transferencia a `FUNDS_RESERVED`.
7. El **despachador de pagos** de `transfer-service` toma la transferencia y llama a la red (`POST /payments`) **fuera de cualquier transacción**, con el `transferId` como referencia.
8. La red responde `ACCEPTED`. `transfer-service` pasa a `CAPTURING` y envía `CaptureFunds`.
9. `account-service` registra el asiento: débito `TRANSFER_OUT` en la cuenta del cliente y crédito en la cuenta de sistema `CLEARING` de esa moneda. La reserva pasa a `CAPTURED`. Publica `FundsCaptured`.
10. `transfer-service` marca la transferencia como `COMPLETED`.

### Flujos alternativos

- **5a. La reserva no supera las validaciones** (por ejemplo, el saldo se gastó entre los pasos 3 y 5): `account-service` publica `LedgerCommandRejected` y la transferencia pasa a `REJECTED` con ese motivo. No se llama a la red.
- **8a. La red rechaza el pago:** `transfer-service` pasa a `RELEASING` y envía `ReleaseFunds` (la **compensación**). `account-service` libera la reserva sin registrar asientos y publica `FundsReleased`. La transferencia termina `REJECTED`.
- **8b. La red no responde a tiempo:** **un timeout no es un rechazo**. La red pudo procesar el pago y perder la respuesta. La transferencia pasa a `CONFIRMATION_UNKNOWN` con la reserva intacta y continúa en UC-08.
- **7a. La red rechaza la conexión o responde `5xx`:** el pago no llegó a procesarse. Se reintenta con la misma referencia. Si se agotan los reintentos o el circuito está abierto, la transferencia sigue en `FUNDS_RESERVED` y el despachador lo vuelve a intentar más tarde.
- **7b. `transfer-service` se cae entre los pasos 6 y 7:** el despachador encuentra la transferencia en `FUNDS_RESERVED` al volver y la envía. Como la red es idempotente por referencia, no importa si el envío llegó a salir antes de la caída.

## Requisitos

### transfer-service

| ID | Requisito (EARS) |
|---|---|
| RF-07.1 | Cuando un cliente envíe una orden con `type` `INTERBANK`, el sistema debe guardar en una sola transacción la clave, la transferencia en `PENDING` y el mensaje `ReserveFunds`, y responder `202` con `Location`. |
| RF-07.2 | Si `type` es `INTERBANK` y falta `destinationBankCode`, no tiene el formato de un BIC de 8 caracteres o es el código de NoviceBank, el sistema debe responder `VALIDATION_FAILED`. |
| RF-07.3 | Si el número de cuenta destino no tiene entre 6 y 20 dígitos, el sistema debe responder `VALIDATION_FAILED`. No se aplica el dígito de control de NoviceBank, porque el formato lo decide el otro banco. |
| RF-07.4 | El sistema debe aplicar a la transferencia interbancaria los mismos límites de importe, moneda y concepto que a la interna (RF-05.2 y RF-05.4). |
| RF-07.5 | El sistema debe pedir la validación previa solo para la cuenta de origen y tratar su respuesta y su indisponibilidad igual que en RF-05.5 y RF-05.6. |
| RF-07.6 | Cuando reciba `FundsReserved`, el sistema debe pasar la transferencia de `PENDING` a `FUNDS_RESERVED`. |
| RF-07.7 | Mientras una transferencia esté en `FUNDS_RESERVED` y su próximo intento haya vencido, el despachador debe reclamarla en una transacción corta, llamar a la red fuera de ella y registrar el resultado en otra transacción. |
| RF-07.8 | El sistema debe enviar a la red el `transferId` como `reference` en todos los intentos de una misma transferencia. |
| RF-07.9 | Cuando la red responda `ACCEPTED`, el sistema debe pasar a `CAPTURING` y guardar `CaptureFunds` en el outbox en la misma transacción. |
| RF-07.10 | Cuando la red responda `REJECTED`, el sistema debe pasar a `RELEASING`, guardar el motivo de la red y `ReleaseFunds` en el outbox en la misma transacción. |
| RF-07.11 | Si la llamada a la red agota el tiempo de respuesta de 3 s, el sistema debe pasar a `CONFIRMATION_UNKNOWN` sin reintentar el envío ni liberar la reserva. |
| RF-07.12 | Si la red rechaza la conexión o responde `5xx`, el sistema debe reintentar hasta 2 veces con la misma referencia, con backoff exponencial. Al agotarlos, o con el circuito abierto, debe dejar la transferencia en `FUNDS_RESERVED` y programar el siguiente intento. |
| RF-07.13 | Cuando reciba `FundsCaptured`, el sistema debe pasar de `CAPTURING` a `COMPLETED`. Cuando reciba `FundsReleased`, debe pasar de `RELEASING` a `REJECTED` con el motivo guardado. |
| RF-07.14 | Mientras una transferencia siga en `PENDING`, `FUNDS_RESERVED`, `CAPTURING` o `RELEASING` más de 5 minutos, el sistema debe registrar una alerta y contarla en `transfers.stuck`, con el estado como etiqueta. |
| RF-07.15 | El sistema nunca debe enviar `ReleaseFunds` para una transferencia que la red haya aceptado. |
| RF-07.16 | El sistema debe devolver el número de cuenta destino enmascarado y nunca registrarlo completo en logs ni en trazas, como en RF-05.19. |
| RF-07.31 | Si la orden no indica `type`, el sistema debe tratarla como `INTERNAL`, para no romper el contrato de UC-05. Si `type` es `INTERNAL` e incluye `destinationBankCode`, o no es un tipo válido, debe responder `VALIDATION_FAILED`. |

### account-service

| ID | Requisito (EARS) |
|---|---|
| RF-07.17 | Cuando reciba una validación previa sin `destinationAccountNumber`, el sistema debe comprobar solo que la cuenta de origen pertenece al cliente, está activa, tiene la moneda de la orden y cubre el importe con su saldo disponible. |
| RF-07.18 | Cuando reciba `ReserveFunds`, el sistema debe repetir las comprobaciones de RF-07.17 con el `initiatorId` del mensaje y, si pasan, crear en una sola transacción una reserva `ACTIVE`, aumentar el saldo retenido, guardar el `messageId` en la inbox y `FundsReserved` en el outbox. |
| RF-07.19 | Si alguna comprobación de la reserva falla, el sistema debe publicar `LedgerCommandRejected` con `commandType` `ReserveFunds` y el motivo. |
| RF-07.20 | Cuando reciba `CaptureFunds`, el sistema debe registrar en una sola transacción un débito `TRANSFER_OUT` en la cuenta del cliente, un crédito en la cuenta `CLEARING` de la moneda, el paso de la reserva a `CAPTURED`, la reducción del saldo retenido y `FundsCaptured` en el outbox. |
| RF-07.21 | El sistema debe capturar una reserva activa aunque la cuenta se haya congelado después de reservar: el otro banco ya pagó y el dinero ya salió. |
| RF-07.22 | Cuando reciba `ReleaseFunds`, el sistema debe pasar la reserva a `RELEASED` y reducir el saldo retenido, sin registrar asientos, y publicar `FundsReleased`. |
| RF-07.23 | Si recibe `CaptureFunds` o `ReleaseFunds` para una reserva que ya está en ese mismo estado final, el sistema debe publicar de nuevo el evento correspondiente sin repetir efectos. |
| RF-07.24 | Si recibe `CaptureFunds` para una reserva liberada, o `ReleaseFunds` para una capturada, el sistema no debe modificar nada, debe enviar el mensaje al DLT y registrar una alerta. Es una incoherencia que solo puede resolver una persona. |
| RF-07.25 | El sistema debe garantizar como mucho una reserva por `transferId`, con una restricción única en la base de datos. |

### clearing-network-simulator

| ID | Requisito (EARS) |
|---|---|
| RF-07.26 | Cuando reciba un pago con una referencia nueva, el simulador debe procesarlo y guardar su resultado. |
| RF-07.27 | Cuando reciba un pago con una referencia ya procesada y el mismo contenido, debe devolver el resultado original sin procesarlo otra vez. Con contenido distinto, debe responder `409` `REFERENCE_CONFLICT`. |
| RF-07.28 | Cuando se consulte una referencia, debe devolver su estado, o `404` si nunca la recibió. |
| RF-07.29 | El simulador debe decidir su comportamiento por el final del número de cuenta destino, según la tabla de comportamientos, para que las pruebas sean deterministas. |
| RF-07.30 | Donde se configuren porcentajes de fallo, el simulador debe aplicar al resto de pagos demoras, errores `503` y respuestas perdidas aleatorias, para las pruebas de carga de la fase 5. |

## Motivos de rechazo

Además de los de la reserva, que son los de [UC-05](UC-05-transferencia-interna.md#motivos-de-rechazo) aplicados a la cuenta de origen (`SOURCE_ACCOUNT_NOT_FOUND`, `ACCOUNT_NOT_ACTIVE`, `CURRENCY_MISMATCH` e `INSUFFICIENT_FUNDS`):

| Motivo | Causa |
|---|---|
| `BENEFICIARY_ACCOUNT_NOT_FOUND` | El otro banco no tiene esa cuenta o no puede recibir |
| `BENEFICIARY_BANK_REJECTED` | El otro banco o la red rechazaron el pago por otro motivo, incluido un código de banco desconocido |
| `DISCARDED_BY_OPERATOR` | Un operador descartó la transferencia en revisión manual (UC-09) |

## API

### Crear transferencia interbancaria (transfer-service)

Es el mismo recurso que la transferencia interna. El campo `type` indica de forma explícita si el destino está en otro banco (`INTERBANK`) o en NoviceBank (`INTERNAL`). Es opcional y vale `INTERNAL` por defecto, así que los clientes de UC-05 no cambian.

```http
POST /api/v1/transfers
Authorization: Bearer <token>
Idempotency-Key: 9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d
Content-Type: application/json

{
  "type": "INTERBANK",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationBankCode": "ACMEBK01",
  "destinationAccountNumber": "40021937",
  "amount": "250.00",
  "currency": "USD",
  "description": "Rent"
}
```

```http
HTTP/1.1 202 Accepted
Location: /api/v1/transfers/1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b
Content-Type: application/json

{
  "id": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
  "type": "INTERBANK",
  "status": "PENDING",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationBankCode": "ACMEBK01",
  "destinationAccountNumber": "****1937",
  "amount": "250.00",
  "currency": "USD",
  "description": "Rent",
  "createdAt": "2026-12-20T10:15:00Z"
}
```

- El número de otro banco puede ser más corto que los 12 dígitos de NoviceBank. Se enmascara igual: asteriscos y los 4 últimos dígitos.
- En el extracto (UC-04), la captura aparece como `TRANSFER_OUT` con la contraparte enmascarada y un campo nuevo, `counterpartyBankCode`. Es un cambio compatible: los clientes que no lo conocen lo ignoran.
- Las consultas de UC-06 devuelven los nuevos estados y campos sin cambios en sus endpoints. `Retry-After` vale `1` en los estados que avanzan solos, `10` en `CONFIRMATION_UNKNOWN` y no aparece en `MANUAL_REVIEW`, que depende de una persona.

### Validación previa (account-service)

Igual que en UC-05, sin `destinationAccountNumber`:

```json
{
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "amount": "250.00",
  "currency": "USD"
}
```

### Red interbancaria (clearing-network-simulator)

```http
POST /payments
Content-Type: application/json

{
  "reference": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
  "originBankCode": "NOVBNK01",
  "beneficiaryBankCode": "ACMEBK01",
  "beneficiaryAccountNumber": "40021937",
  "amount": "250.00",
  "currency": "USD"
}
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{ "reference": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b", "status": "ACCEPTED", "processedAt": "2026-12-20T10:15:01Z" }
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{ "reference": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b", "status": "REJECTED", "reason": "ACCOUNT_NOT_FOUND" }
```

`GET /payments/{reference}` devuelve el mismo cuerpo, `status` `PROCESSING` si todavía no hay resultado o `404` si la referencia no llegó nunca. La referencia es el `transferId`, un UUID sin datos personales, así que puede ir en la URL.

#### Comportamientos del simulador

Según los 4 últimos dígitos del número de cuenta destino:

| Final | Comportamiento | Para probar |
|---|---|---|
| `9001` | Rechaza con `ACCOUNT_NOT_FOUND` | Compensación (8a) |
| `9002` | Procesa y acepta, pero responde después del timeout | Respuesta perdida, conciliación aceptada (UC-08) |
| `9003` | Descarta sin procesar el primer envío de cada referencia y no responde. Los siguientes los acepta | Pago que nunca llegó, reenvío (UC-08) |
| `9004` | Acepta la petición y queda en `PROCESSING` para siempre | Plazo agotado y revisión manual (UC-09) |
| `9005` | Responde `503` sin procesar | Reintentos y circuit breaker (7a) |
| Cualquier otro | Acepta de inmediato | Camino principal |

Los códigos de banco conocidos se configuran en el simulador. Un código desconocido se rechaza con `UNKNOWN_BANK`, que transfer-service traduce a `BENEFICIARY_BANK_REJECTED`.

## Errores de `POST /api/v1/transfers`

Los mismos de UC-05, con dos diferencias: los motivos de rechazo de la validación previa se limitan a los de la cuenta de origen, y `VALIDATION_FAILED` cubre también el tipo, el código de banco, su coherencia con el tipo y el formato del número externo.

## Criterios de aceptación

```gherkin
Escenario: CA-07.1 Transferencia interbancaria aceptada
  Dado que alice tiene una cuenta USD con 1000.00
  Cuando transfiere 250.00 USD a la cuenta "40021937" del banco ACMEBK01
  Entonces recibe 202 con type INTERBANK y status PENDING
  Y la transferencia termina COMPLETED
  Y alice tiene balance 750.00 y availableBalance 750.00
  Y la cuenta CLEARING USD recibió un crédito de 250.00
  Y la red tiene un único pago con esa referencia

Escenario: CA-07.2 Fondos reservados mientras la red decide
  Dado que alice tiene 1000.00 y una transferencia interbancaria de 250.00 en FUNDS_RESERVED
  Cuando consulta su cuenta
  Entonces balance es 1000.00 y availableBalance es 750.00
  Y su extracto todavía no muestra el movimiento

Escenario: CA-07.3 La red rechaza el pago
  Dado que alice tiene 1000.00
  Cuando transfiere 250.00 a una cuenta que termina en 9001
  Entonces la transferencia termina REJECTED con motivo BENEFICIARY_ACCOUNT_NOT_FOUND
  Y alice tiene balance 1000.00 y availableBalance 1000.00
  Y no hay asientos de esa transferencia

Escenario: CA-07.4 Saldo gastado antes de reservar
  Dado que una transferencia interbancaria de 150.00 superó la validación previa
  Y otra operación deja la cuenta de alice en 0.00 antes de la reserva
  Cuando account-service procesa ReserveFunds
  Entonces la transferencia pasa a REJECTED con motivo INSUFFICIENT_FUNDS
  Y nunca se llama a la red

Escenario: CA-07.5 Timeout de la red
  Cuando alice transfiere a una cuenta que termina en 9002
  Entonces la transferencia pasa a CONFIRMATION_UNKNOWN
  Y la reserva sigue ACTIVE

Escenario: CA-07.6 Red caída
  Dado que la red responde 503 a todos los pagos
  Cuando alice crea una transferencia interbancaria
  Entonces la transferencia sigue en FUNDS_RESERVED
  Y el circuito hacia la red se abre tras varios fallos
  Y cuando la red vuelve, el despachador envía el pago y la transferencia termina COMPLETED

Escenario: CA-07.7 Caída de transfer-service antes de llamar a la red
  Dado que una transferencia está en FUNDS_RESERVED y transfer-service se detiene antes de enviarla
  Cuando vuelve a arrancar
  Entonces el pago se envía una sola vez y la transferencia termina COMPLETED

Escenario: CA-07.8 Captura duplicada
  Dado que CaptureFunds se entrega dos veces a account-service
  Cuando se procesan ambas entregas
  Entonces el asiento se registra una sola vez

Escenario: CA-07.9 Incoherencia entre captura y liberación
  Dado que la reserva de una transferencia está RELEASED
  Cuando llega CaptureFunds para esa transferencia
  Entonces ningún saldo cambia
  Y el mensaje termina en ledger.commands.v1-dlt con una alerta

Escenario: CA-07.10 Código de banco de NoviceBank
  Cuando alice transfiere con type INTERBANK y destinationBankCode NOVBNK01
  Entonces recibe 400 con code VALIDATION_FAILED

Escenario: CA-07.11 Dinero conservado con la red fallando
  Dado que el simulador falla, se demora y pierde respuestas al azar
  Cuando se envían 200 transferencias interbancarias
  Entonces, una vez conciliadas todas, la suma de los asientos por moneda es cero
  Y ningún saldo disponible es negativo
  Y cada transferencia COMPLETED tiene exactamente un pago aceptado en la red

Escenario: CA-07.12 Tipo incoherente con el destino
  Cuando alice envía una orden con type INTERBANK sin destinationBankCode
  O una orden con type INTERNAL y destinationBankCode ACMEBK01
  Entonces recibe 400 con code VALIDATION_FAILED
  Y no se crea ninguna transferencia

Escenario: CA-07.13 Tipo por defecto
  Cuando alice envía una orden como las de UC-05, sin type
  Entonces se trata como INTERNAL
```

## Requisitos no funcionales

- La llamada a la red tiene un bulkhead propio, para que una red lenta no consuma los hilos que necesitan las demás operaciones.
- Toda la saga, desde el `POST` hasta el evento final, aparece como una sola traza, incluida la llamada a la red.
- Con la red respondiendo de inmediato, el 95 % de las transferencias interbancarias llega a `COMPLETED` en menos de 3 s en local.

## Notas técnicas

- **Por qué un despachador y no una llamada desde el consumidor:** el consumidor de `FundsReserved` solo cambia el estado. Si llamara a la red, una red lenta bloquearía la partición de Kafka, y una caída entre el commit y la llamada dejaría la transferencia sin enviar. El despachador sondea `FUNDS_RESERVED` con `FOR UPDATE SKIP LOCKED` y un plazo de reclamo, igual que el publicador del outbox.
- **Un solo responsable de reintentar:** Resilience4j reintenta los fallos que con seguridad no procesaron el pago (conexión rechazada, `5xx`). El timeout no se reintenta: lo resuelve la conciliación, que pregunta antes de reenviar (UC-08).
- **Cuenta `CLEARING`:** cuenta de sistema por moneda, sin saldo materializado, como `FUNDING`. Representa el dinero en tránsito hacia otros bancos.
- **Por qué la reserva y no un débito directo:** si se debitara antes de llamar a la red, un rechazo exigiría un asiento inverso y el extracto mostraría dos movimientos que nunca ocurrieron para el cliente. La reserva solo afecta al saldo disponible, y el extracto refleja únicamente lo que salió de verdad.
- **El simulador no se registra en Eureka** porque representa a un tercero. transfer-service lo llama por una URL configurada.
- **Lo aprendido en la fase 3:** el circuito hacia la red está por fuera del reintento, como el de la validación previa ([ADR 0006](../adr/0006-resilience4j-para-llamadas-http.md)), y un `504` del gateway en el `POST` se resuelve repitiendo con la misma `Idempotency-Key`.

## Tareas de implementación

### clearing-network-simulator

- [ ] Módulo nuevo con `POST /payments` y `GET /payments/{reference}`, idempotente por referencia y con su propia base de datos o almacenamiento en memoria.
- [ ] Comportamientos deterministas por el final del número de cuenta y porcentajes de fallo configurables.

### account-service

- [ ] Migración con la cuenta `CLEARING` por moneda, la tabla `fund_hold` y su restricción única por `transferId`.
- [ ] Validación previa sin destino.
- [ ] Casos de uso `ReserveFunds`, `CaptureFunds` y `ReleaseFunds`, con inbox, outbox y DLT.
- [ ] Contrato de los mensajes nuevos en `contracts/kafka/`.

### transfer-service

- [ ] Campo `type` en la petición, con `INTERNAL` por defecto y validación de su coherencia con `destinationBankCode`.
- [ ] Tipo `INTERBANK` y estados de la saga en el agregado `Transfer`, con pruebas unitarias de las transiciones.
- [ ] Despachador de pagos con reclamo por `SKIP LOCKED`, cliente HTTP con timeout, reintento, circuit breaker y bulkhead.
- [ ] Consumidores de `FundsReserved`, `FundsCaptured` y `FundsReleased`.
- [ ] Vigilante de transferencias atascadas ampliado a los estados intermedios.

### Pruebas

- [ ] Pruebas de integración con WireMock haciendo de red para CA-07.3 a CA-07.6, y de validación para CA-07.10, CA-07.12 y CA-07.13.
- [ ] Pruebas de punta a punta con el simulador para CA-07.1, CA-07.3, CA-07.6 y CA-07.7, y prueba de integración de account-service para CA-07.8 y CA-07.9.
- [ ] CA-07.11 en `e2e-tests`, con el simulador en modo aleatorio.
