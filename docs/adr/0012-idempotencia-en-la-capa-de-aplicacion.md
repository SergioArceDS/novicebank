# ADR 0012: Idempotencia de las órdenes HTTP en la capa de aplicación

- **Estado:** Aceptado
- **Fecha:** 2026-12-15

## Contexto

Las órdenes que mueven dinero o crean recursos (abrir cuenta, depósito y, en la fase 2, transferencia) llevan la cabecera `Idempotency-Key`. El contrato está en [`convenciones.md`](../api/convenciones.md#cabecera-idempotency-key): repetir la misma petición devuelve la misma respuesta sin ejecutar nada, y reutilizar la clave con otro contenido es un error.

La garantía solo es real si el registro de la clave y el cambio de negocio se confirman o se deshacen juntos. Si se guardan en transacciones distintas, una caída entre ambas deja una clave sin operación o una operación sin clave.

## Decisión

- **La clave viaja en el comando del caso de uso** (`OpenAccountCommand`, `MakeDemoDepositCommand`). La idempotencia forma parte del contrato del caso de uso, no del transporte.
- **Una sola transacción**, abierta por el servicio de aplicación, contiene tres pasos:
  1. Reclamar la clave con `INSERT ... ON CONFLICT DO NOTHING` en `idempotency_record`, con clave primaria `(owner_id, operation, idempotency_key)`.
  2. Ejecutar la operación.
  3. Guardar su resultado en la misma fila.
- **Se guarda el resultado del caso de uso, no los bytes HTTP.** El código de estado depende solo de la operación (201 al abrir, 200 al depositar), así que el controlador reconstruye la misma respuesta a partir del resultado guardado y añade `Idempotent-Replayed: true`.
- **La huella** es un SHA-256 de la operación y de los campos del comando en forma canónica. Por ejemplo, `500.0` y `500.00` producen la misma huella.
- **La espera por una petición en curso la resuelve PostgreSQL.** Si otra transacción reclamó la misma clave y no ha terminado, el `INSERT` espera a que termine. Esa espera se limita con `lock_timeout`, 5 s por defecto. Si se agota, la respuesta es `409` con `Retry-After`. Si la primera petición falla, su reclamación se deshace y la segunda se ejecuta con normalidad.
- **Una tarea programada purga** cada hora las claves con más de 24 horas. Es idempotente, así que no necesita coordinación entre instancias.

## Alternativas consideradas

- **Filtro HTTP que guarda la respuesta serializada.** Obliga a abrir la transacción en la capa web y mezcla detalles HTTP con la persistencia. Además, ArchUnit impide que un adaptador de entrada use uno de salida.
- **Estado `IN_PROGRESS` en la fila con sondeo.** Necesita confirmar la reclamación en una transacción propia, y entonces una caída deja claves bloqueadas que alguien debe liberar. Con la espera nativa de PostgreSQL no hay estados intermedios visibles.
- **Bloqueo en Redis o en memoria.** No participa en la transacción de la base de datos, así que no evita la ventana entre ambos sistemas. Además, añade una pieza de infraestructura.

## Consecuencias

- Los `4xx` y `5xx` no consumen la clave, porque la excepción deshace toda la transacción, reclamación incluida.
- Una petición que espera ocupa una conexión del pool durante como máximo `in-progress-wait`.
- transfer-service necesitará el mismo mecanismo en la fase 2. Entonces se decidirá si se extrae a un módulo compartido o se mantiene duplicado, según cuánto diverja.
