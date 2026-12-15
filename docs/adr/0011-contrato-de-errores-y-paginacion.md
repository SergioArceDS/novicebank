# ADR 0011: Problem Details para errores y paginación por cursor

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

Todos los servicios deben responder los errores de la misma forma, y los clientes deben poder distinguirlos sin interpretar textos. Además, el extracto de una cuenta crece sin límite y se consulta del movimiento más reciente al más antiguo.

## Decisión

- **Errores en formato Problem Details (RFC 9457)**, con `application/problem+json`. Se añaden las extensiones `code` (código estable en mayúsculas), `errors` (para fallos de validación) y `traceId`.
- **Respuestas correctas con DTO planos**, sin sobre genérico (`success`, `data`). El código de estado HTTP ya indica el resultado.
- **Paginación por cursor** (*keyset*) en el extracto y en el historial de transferencias: `?limit=20&cursor=...`. La respuesta incluye `nextCursor`.
- **Versión en la ruta** (`/api/v1/...`), con el versionado nativo de Spring Framework 7.

## Alternativas consideradas

- **Paginación por número de página (`page` y `size`):** si llegan movimientos nuevos mientras se pagina, aparecen registros duplicados. Además, `OFFSET` es cada vez más lento en tablas grandes.
- **Sobre de respuesta propio:** duplica la información del código HTTP y no es un estándar.

## Consecuencias

- La consulta del extracto usa un índice sobre el orden de los movimientos y mantiene un rendimiento estable con millones de filas.
- El cursor es opaco para el cliente: se codifica en Base64 y no debe interpretarse.
- No se puede saltar a una página concreta, algo que un extracto no necesita.
