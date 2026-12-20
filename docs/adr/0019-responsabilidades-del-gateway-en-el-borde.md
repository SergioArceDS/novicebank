# ADR 0019: Responsabilidades del gateway en el borde

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

Desde la fase 3, todo el tráfico externo entra por `api-gateway`. El [ADR 0007](0007-gateway-web-mvc.md) eligió Spring Cloud Gateway sobre Web MVC y fijó su papel general. Al implementarlo hubo que concretar qué rutas expone, qué cabeceras acepta del cliente, cómo responde cuando un servicio falla y cómo se protege con CORS.

## Decisión

### Rutas

- Solo se exponen `/api/v1/accounts/**` (hacia `account-service`) y `/api/v1/transfers/**` (hacia `transfer-service`). Cualquier otra ruta responde `404`.
- La validación previa (`/api/v1/transfer-eligibility-checks`) **no se expone**: es una llamada interna entre servicios.
- Del Actuator solo se exponen `health` e `info`; el resto responde `403`.
- Las rutas se declaran en Java (`GatewayRoutes`), no en YAML. Concreta el `lb://` del ADR 0007: el reintento del [ADR 0020](0020-reintento-en-el-gateway-solo-ante-conexion-rechazada.md) debe envolver al filtro de balanceo, y ese orden es explícito y comprobable en código.

### Seguridad

- El gateway valida el JWT (firma, emisor, audiencia `novicebank-api` y expiración) y responde `401` con Problem Details. No comprueba roles: lo hacen los servicios, que vuelven a validar el token ([ADR 0004](0004-keycloak-como-proveedor-de-identidad.md)).
- Elimina las cabeceras de identidad que pueda enviar el cliente (`X-User-Id`, `X-User-Roles`, `X-Forwarded-User` y similares), para que ningún servicio confíe por error en ellas.
- No confía en ningún proxy (`trusted-proxies: ^$`). Las cabeceras `X-Forwarded-*` y `Forwarded` del cliente se descartan y se sustituyen por los valores reales de la conexión. Se configura con `GATEWAY_TRUSTED_PROXIES` cuando haya un balanceador delante.
- CORS está **cerrado por defecto**. Los orígenes permitidos se configuran con `GATEWAY_CORS_ALLOWED_ORIGINS`, solo para `/api/**`, con `GET` y `POST` y las cabeceras que la API usa.

### Errores

Los errores propios del gateway usan el mismo contrato que los servicios ([ADR 0011](0011-contrato-de-errores-y-paginacion.md)), con `traceId`. Los errores de los servicios pasan sin modificar.

| Situación | Respuesta |
|---|---|
| El servicio no responde en 5 s | `504 GATEWAY_TIMEOUT` |
| No hay instancias registradas o la conexión se rechaza | `503 SERVICE_UNAVAILABLE` |
| Ruta sin destino | `404 NOT_FOUND` |
| El usuario supera su límite de peticiones ([ADR 0026](0026-limite-de-peticiones-por-usuario-en-el-gateway.md)) | `429 TOO_MANY_REQUESTS` con `Retry-After` |

El timeout de conexión es de 1 s y el de respuesta de 5 s (`GATEWAY_CONNECT_TIMEOUT`, `GATEWAY_RESPONSE_TIMEOUT`).

## Alternativas consideradas

- **Rutas en YAML:** más compactas, pero el orden de los filtros queda implícito y el reintento propio no se puede declarar ahí.
- **Comprobar roles en el gateway:** duplicaría reglas que ya viven en los servicios y daría una falsa sensación de que el gateway es la única barrera.
- **CORS abierto a `localhost` por defecto:** cómodo, pero el puerto 3000 ya lo usa Grafana, y un origen permitido por error es un riesgo silencioso.

## Consecuencias

- Los clientes solo necesitan conocer `http://localhost:8080`. Los puertos de los servicios siguen abiertos en local para depurar.
- Un `504` no significa que la orden no se ejecutara: el cliente debe consultar el resultado o repetir con la misma `Idempotency-Key`.
- El límite de peticiones por usuario se añade en la fase 5 ([ADR 0026](0026-limite-de-peticiones-por-usuario-en-el-gateway.md)): responde `429 TOO_MANY_REQUESTS` con `Retry-After`.
