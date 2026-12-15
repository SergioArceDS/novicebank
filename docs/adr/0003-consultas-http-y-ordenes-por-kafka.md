# ADR 0003: Consultas por HTTP, órdenes por Kafka con outbox e inbox

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

`transfer-service` necesita que `account-service` mueva dinero. Si lo pide por HTTP síncrono, la disponibilidad de una transferencia pasa a depender de que ambos servicios estén vivos a la vez (acoplamiento temporal). Además, guardar en la base de datos y publicar en Kafka son dos operaciones sin transacción común: si el proceso cae entre ambas, una orden se pierde o se publica algo que nunca se confirmó.

## Decisión

- Las **consultas** (validación previa, saldo) usan HTTP síncrono con timeout, reintento acotado y circuit breaker.
- Las **órdenes que mueven dinero** viajan por Kafka (`ledger.commands.v1`) y sus resultados vuelven como eventos (`ledger.events.v1`).
- **Transactional Outbox:** el mensaje se guarda en `outbox_message` en la misma transacción que el cambio de negocio. Un proceso lo publica después, leyendo con `FOR UPDATE SKIP LOCKED`.
- **Inbox:** cada consumidor registra el `messageId` procesado en la misma transacción que su efecto. Un duplicado se descarta.
- La clave de partición es `transferId`, para conservar el orden de los mensajes de una misma transferencia.
- El contexto de traza (`traceparent`) se guarda en el outbox para no perder la traza distribuida.

## Alternativas consideradas

- **HTTP síncrono para todo:** más simple, pero si `account-service` cae, la transferencia falla en lugar de esperar.
- **Publicar en Kafka justo después de guardar:** se pierden mensajes ante una caída entre ambos pasos.
- **Debezium (Change Data Capture):** es robusto, pero añade Kafka Connect y otra pieza que operar. Queda como mejora futura.
- **Transacciones de Kafka (exactly-once):** solo cubren Kafka, no la base de datos ni los efectos externos.

## Consecuencias

- La entrega es "al menos una vez" y el efecto es único gracias a la inbox. Nunca se afirma *exactly-once*.
- Las transferencias son asíncronas: el `POST` responde `202 Accepted` y el cliente consulta el estado.
- Se necesitan un proceso de publicación, purga de tablas outbox e inbox y un vigilante de transferencias atascadas.
