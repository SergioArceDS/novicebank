# ADR 0016: Idempotencia, outbox e inbox implementados en cada servicio

- **Estado:** Aceptado
- **Fecha:** 2026-12-16

## Contexto

El [ADR 0012](0012-idempotencia-en-la-capa-de-aplicacion.md) dejó pendiente si el mecanismo de idempotencia se extraería a un módulo compartido cuando transfer-service lo necesitara. En la fase 2 ambos servicios necesitan además un outbox y una inbox.

## Decisión

Cada servicio tiene su propia implementación de la idempotencia HTTP, del outbox y de la inbox, con sus tablas y migraciones en su base de datos. No se crea una librería compartida.

## Alternativas consideradas

- **Librería compartida (por ejemplo, `messaging-support`).** Evita duplicar unas 200 líneas, pero tendría que distribuir migraciones SQL o pedir a cada servicio que las copie. Además, acopla las versiones: un cambio en la librería obliga a desplegar todos los servicios que la usan, y su evolución deja de ser independiente.
- **Debezium para el outbox.** Ya descartado en el [ADR 0003](0003-consultas-http-y-ordenes-por-kafka.md).

## Consecuencias

- Hay código parecido en dos servicios. Es una duplicación deliberada: cada servicio es dueño de su esquema y puede cambiar su mecanismo sin coordinarse con nadie.
- Las reglas comunes (formato del sobre, cabeceras, garantías de entrega) se mantienen en un solo sitio: [`api/mensajes.md`](../api/mensajes.md) y los JSON Schema de `contracts/`.
- Si aparece un tercer servicio con las mismas necesidades, se revisará la decisión.
