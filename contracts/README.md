# Contratos de mensajes

JSON Schema (draft 2020-12) de los mensajes de Kafka. Son la fuente de verdad del formato. La documentación de cada mensaje, con sus reglas de evolución y garantías de entrega, está en [`docs/api/mensajes.md`](../docs/api/mensajes.md).

| Archivo | Mensaje | Topic |
|---|---|---|
| [`kafka/envelope.schema.json`](kafka/envelope.schema.json) | Sobre común y tipos compartidos | Todos |
| [`kafka/post-internal-transfer.v1.schema.json`](kafka/post-internal-transfer.v1.schema.json) | `PostInternalTransfer` v1 | `ledger.commands.v1` |
| [`kafka/internal-transfer-posted.v1.schema.json`](kafka/internal-transfer-posted.v1.schema.json) | `InternalTransferPosted` v1 | `ledger.events.v1` |
| [`kafka/ledger-command-rejected.v1.schema.json`](kafka/ledger-command-rejected.v1.schema.json) | `LedgerCommandRejected` v1 | `ledger.events.v1` |
| [`kafka/reserve-funds.v1.schema.json`](kafka/reserve-funds.v1.schema.json) | `ReserveFunds` v1 | `ledger.commands.v1` |
| [`kafka/funds-reserved.v1.schema.json`](kafka/funds-reserved.v1.schema.json) | `FundsReserved` v1 | `ledger.events.v1` |
| [`kafka/capture-funds.v1.schema.json`](kafka/capture-funds.v1.schema.json) | `CaptureFunds` v1 | `ledger.commands.v1` |
| [`kafka/funds-captured.v1.schema.json`](kafka/funds-captured.v1.schema.json) | `FundsCaptured` v1 | `ledger.events.v1` |
| [`kafka/release-funds.v1.schema.json`](kafka/release-funds.v1.schema.json) | `ReleaseFunds` v1 | `ledger.commands.v1` |
| [`kafka/funds-released.v1.schema.json`](kafka/funds-released.v1.schema.json) | `FundsReleased` v1 | `ledger.events.v1` |
| [`kafka/transfer-completed.v1.schema.json`](kafka/transfer-completed.v1.schema.json) | `TransferCompleted` v1 | `transfer.events.v1` |
| [`kafka/transfer-rejected.v1.schema.json`](kafka/transfer-rejected.v1.schema.json) | `TransferRejected` v1 | `transfer.events.v1` |
| [`kafka/transfer-under-review.v1.schema.json`](kafka/transfer-under-review.v1.schema.json) | `TransferUnderReview` v1 | `transfer.events.v1` |

- Cada versión incompatible de un mensaje tiene su propio archivo (`.v2.schema.json`), y los consumidores admiten ambas durante la transición.
- Los schemas admiten campos adicionales, porque añadir un campo opcional es un cambio compatible y los consumidores ignoran los que no conocen.
- Las pruebas de integración de cada servicio validan contra estos schemas lo que publican y lo que reciben ([ADR 0017](../docs/adr/0017-contratos-de-mensajes-y-pruebas-de-punta-a-punta.md)).
