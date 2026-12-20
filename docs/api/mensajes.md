# Contratos de mensajes (Kafka)

Los mensajes forman parte de la API pública de cada servicio, igual que sus endpoints. Cada mensaje tiene su JSON Schema en [`contracts/kafka/`](../../contracts/README.md), y las pruebas de cada servicio comprueban que lo que produce y lo que consume lo cumple ([ADR 0017](../adr/0017-contratos-de-mensajes-y-pruebas-de-punta-a-punta.md)).

## Topics

| Topic | Productor | Consumidor | Clave | Particiones (local) | Fase |
|---|---|---|---|---|---|
| `ledger.commands.v1` | transfer-service | account-service | `transferId` | 3 | 2 |
| `ledger.events.v1` | account-service | transfer-service | `transferId` | 3 | 2 |
| `transfer.events.v1` | transfer-service | notification-service | `transferId` | 3 | 5 |

- Cada topic consumido tiene su dead-letter topic con el sufijo `-dlt`, por ejemplo `ledger.commands.v1-dlt`.
- Los topics se crean de forma explícita al levantar la infraestructura. La creación automática de topics está desactivada.
- Con 3 particiones, las dos instancias de `account-service` se reparten el trabajo.

## Sobre común

Todos los mensajes comparten esta estructura en el valor:

```json
{
  "messageId": "5f4e3d2c-1b0a-4987-8654-3210fedcba98",
  "type": "PostInternalTransfer",
  "schemaVersion": 1,
  "occurredAt": "2026-12-14T16:02:10.512Z",
  "payload": { }
}
```

| Campo | Descripción |
|---|---|
| `messageId` | UUID único del mensaje. Es la clave de deduplicación en la inbox del consumidor |
| `type` | Nombre del mensaje. El consumidor decide cómo procesarlo según este campo |
| `schemaVersion` | Versión del contenido de `payload` |
| `occurredAt` | Momento en que se produjo el hecho o se emitió la orden, en UTC |
| `payload` | Datos propios de cada mensaje |

**Cabeceras de Kafka:** `traceparent`, con el contexto de traza W3C, y `type`, repetido para poder filtrar sin deserializar.

## Reglas de evolución

- **Cambios compatibles** (se mantiene la versión): añadir un campo opcional. Los consumidores ignoran los campos que no conocen.
- **Cambios incompatibles** (eliminar o renombrar un campo, cambiar su tipo o su significado): se sube `schemaVersion` y el consumidor admite ambas versiones durante la transición. Si el cambio afecta a todo el topic, se crea uno nuevo con sufijo `v2`.
- Las órdenes (`commands`) se nombran en imperativo y los hechos (`events`), en pasado.

## Mensajes de la fase 2

### `PostInternalTransfer`

Topic `ledger.commands.v1`. Orden de transfer-service para registrar una transferencia interna.

```json
{
  "transferId": "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910",
  "initiatorId": "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationAccountNumber": "731904628559",
  "amount": "150.00",
  "currency": "USD",
  "description": "Dinner"
}
```

`initiatorId` es el `sub` del cliente que creó la orden. account-service lo usa para comprobar que la cuenta de origen le pertenece.

`destinationAccountNumber` viaja completo porque account-service lo necesita para encontrar la cuenta destino, aunque la validación previa no haya respondido. Es el único mensaje que lo lleva. Los consumidores no deben registrarlo en logs ni en atributos de traza.

### `InternalTransferPosted`

Topic `ledger.events.v1`. La transferencia se registró en el libro mayor.

```json
{
  "transferId": "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910",
  "ledgerTransactionId": "9b7a6c5d-4e3f-4a2b-8c1d-0e9f8a7b6c5d",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "sourceOwnerId": "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b",
  "destinationAccountId": "2b3c4d5e-6f7a-4b8c-9d0e-1f2a3b4c5d6e",
  "destinationOwnerId": "a9b8c7d6-e5f4-4321-8fed-cba987654321",
  "amount": "150.00",
  "currency": "USD",
  "postedAt": "2026-12-14T16:02:11.034Z"
}
```

Los identificadores de los propietarios permiten que `notification-service` avise por correo a ambos clientes en la fase 5. Los eventos llevan el `sub` de cada cliente, nunca su dirección de correo.

### `LedgerCommandRejected`

Topic `ledger.events.v1`. La orden no superó las validaciones de account-service.

```json
{
  "transferId": "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910",
  "commandType": "PostInternalTransfer",
  "reason": "INSUFFICIENT_FUNDS"
}
```

`reason` toma uno de los motivos de rechazo de [UC-05](../casos-de-uso/UC-05-transferencia-interna.md#motivos-de-rechazo). En la fase 4, `commandType` puede ser también `ReserveFunds`.

## Mensajes de la fase 4

Especificados en [UC-07](../casos-de-uso/UC-07-transferencia-interbancaria.md), con sus JSON Schema en `contracts/kafka/`.

### `ReserveFunds`

Topic `ledger.commands.v1`. Orden para retener fondos en la cuenta de origen de una transferencia interbancaria.

```json
{
  "transferId": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
  "initiatorId": "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "amount": "250.00",
  "currency": "USD"
}
```

### `FundsReserved`

Topic `ledger.events.v1`. La reserva está activa y el saldo disponible ya la descuenta.

```json
{
  "transferId": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
  "holdId": "3a2b1c0d-9e8f-4a7b-8c6d-5e4f3a2b1c0d",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "amount": "250.00",
  "currency": "USD",
  "reservedAt": "2026-12-20T10:15:00.412Z"
}
```

### `CaptureFunds`

Topic `ledger.commands.v1`. La red aceptó el pago: convertir la reserva en un asiento contra la cuenta `CLEARING`.

```json
{
  "transferId": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
  "description": "Rent",
  "counterpartyBankCode": "ACMEBK01",
  "counterpartyAccountNumberMasked": "****1937"
}
```

El destino viaja enmascarado porque account-service solo lo necesita para el extracto. `counterpartyBankCode` es un BIC de 8 caracteres y `counterpartyAccountNumberMasked` tiene entre 2 y 16 asteriscos seguidos de los 4 últimos dígitos.

### `FundsCaptured`

Topic `ledger.events.v1`. El dinero salió de la cuenta del cliente.

```json
{
  "transferId": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
  "ledgerTransactionId": "8c7b6a59-4d3e-4f2a-9b1c-0d9e8f7a6b5c",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "amount": "250.00",
  "currency": "USD",
  "postedAt": "2026-12-20T10:15:01.230Z"
}
```

### `ReleaseFunds` y `FundsReleased`

`ReleaseFunds` (topic `ledger.commands.v1`) es la compensación: anula la reserva sin registrar asientos. `FundsReleased` (topic `ledger.events.v1`) confirma que el saldo disponible se recuperó. Ambos llevan solo `transferId`; el evento añade `releasedAt`.

### Motivos de `LedgerCommandRejected`

`ReserveFunds` se rechaza con los motivos de la cuenta de origen de UC-05. `CaptureFunds` y `ReleaseFunds` no se rechazan nunca por reglas de negocio: una reserva activa garantiza los fondos. Una incoherencia, como capturar una reserva liberada o recibir una orden para una transferencia sin reserva, no cambia nada: va al DLT sin reintentos, con un log de alerta y la métrica `ledger.commands.inconsistent` (RF-07.24).

## Mensajes de la fase 5

Especificados en [UC-10](../casos-de-uso/UC-10-avisos-por-correo.md). Los publica transfer-service en `transfer.events.v1`.

### `TransferCompleted`

```json
{
  "transferId": "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910",
  "type": "INTERNAL",
  "initiatorId": "f1e2d3c4-b5a6-4978-8a9b-0c1d2e3f4a5b",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationAccountNumberMasked": "********8559",
  "destinationOwnerId": "a9b8c7d6-e5f4-4321-8fed-cba987654321",
  "destinationAccountId": "2b3c4d5e-6f7a-4b8c-9d0e-1f2a3b4c5d6e",
  "amount": "150.00",
  "currency": "USD",
  "completedAt": "2026-12-14T16:02:11.034Z"
}
```

`destinationOwnerId` y `destinationAccountId` solo aparecen en las internas. Las interbancarias llevan `destinationBankCode`.

### `TransferRejected` y `TransferUnderReview`

Los mismos campos de identificación que `TransferCompleted`, sin los del destinatario interno. `TransferRejected` añade `reason` y `rejectedAt`; `TransferUnderReview`, `manualReviewSince`. `destinationBankCode` aparece solo en las interbancarias, y `TransferUnderReview` solo existe para ellas, porque una interna nunca pasa a revisión manual.

### Cuándo se publican

- Cada evento se guarda en el outbox en la misma transacción que el cambio de estado, igual que las órdenes al libro mayor. Si la transacción se deshace, no se publica nada.
- `TransferCompleted` de una interna se publica al recibir `InternalTransferPosted`, del que toma `destinationOwnerId` y `destinationAccountId`. El de una interbancaria, al recibir `FundsCaptured`.
- `TransferRejected` se publica al recibir `LedgerCommandRejected` o `FundsReleased`. Una transferencia que no supera la validación previa responde `422` y no llega a existir, así que no genera ningún evento.
- Un evento duplicado del libro mayor no publica nada: la inbox lo descarta antes de tocar la transferencia.

### Cómo los consume notification-service

- Grupo de consumidores `notification-service`. En una sola transacción guarda el `messageId` en la inbox y un aviso `PENDING` por destinatario. No llama a nadie mientras consume.
- Un mensaje repetido no crea nada: lo descarta la inbox y, si el mismo hecho llega con otro `messageId`, la restricción única por transferencia, destinatario y tipo de aviso.
- Ignora los tipos que no conoce, sin registrarlos ni enviarlos al DLT, para que un evento nuevo en el topic no lo detenga.
- Un mensaje mal formado o con una `schemaVersion` desconocida va a `transfer.events.v1-dlt` sin reintentos. Un error técnico, como una caída de la base de datos, se reintenta con backoff exponencial y, al agotar los reintentos, va también al DLT sin dejar nada guardado.
- Los contratos están en [`contracts/kafka/`](../../contracts/README.md).

## Garantías de entrega

| Aspecto | Garantía |
|---|---|
| Entrega | Al menos una vez |
| Efecto | Único, gracias a la inbox del consumidor |
| Orden | Garantizado entre mensajes de la misma transferencia, porque comparten clave y partición. No hay orden global entre transferencias |
| Productor | `acks=all` e idempotencia del productor activada |
| Consumidor | Commit del offset después de confirmar la transacción de la base de datos |

Con varios publicadores de outbox en paralelo (`SKIP LOCKED`), dos mensajes de la misma transferencia podrían publicarse en distinto orden. No ocurre en la práctica, porque cada transferencia emite su siguiente orden solo después de recibir la respuesta a la anterior. Aun así, los consumidores validan el estado antes de aplicar un mensaje (RF-05.9).
