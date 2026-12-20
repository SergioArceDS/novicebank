# Convenciones de la API

Reglas comunes a todos los endpoints públicos de NoviceBank. Los casos de uso en [`docs/casos-de-uso`](../casos-de-uso/README.md) las dan por supuestas y solo documentan lo específico de cada uno.

## Puertos locales

| Componente | Puerto | Disponible desde |
|---|---|---|
| api-gateway | 8080 | Fase 3 |
| account-service | 8081 | Fase 1 |
| account-service, segunda instancia | 8084 | Fase 3 |
| transfer-service | 8082 | Fase 2 |
| notification-service | 8083 | Fase 5 |
| clearing-network-simulator | 8090 | Fase 4 |
| Mailpit: SMTP y web | 1025 y 8025 | Fase 5 |
| discovery-server (Eureka) | 8761 | Fase 3 |
| Keycloak | 8180 | Fase 0 |
| PostgreSQL | 5432 | Fase 0 |
| Kafka (desde el host) | 9092 | Fase 0 |
| Grafana | 3000 | Fase 0 |
| OpenTelemetry (gRPC y HTTP) | 4317 y 4318 | Fase 0 |
| Kafka UI (perfil `tools`) | 8085 | Fase 0 |

Todos los puertos se publican solo en `127.0.0.1`, para que no sean accesibles desde otros equipos de la red. Desde la fase 3, todo el tráfico externo entra por el gateway, en el puerto 8080. Los puertos de los servicios siguen abiertos en local para depurar, y dejarán de publicarse cuando los servicios se ejecuten en Docker Compose.

## Rutas y versionado

- Prefijo `/api/v1`, con el versionado nativo de Spring Framework 7 por segmento de ruta.
- Recursos en plural y en kebab-case: `/accounts`, `/demo-deposits`.
- Como máximo dos niveles de anidación: `/accounts/{accountId}/entries`.

## Autenticación y autorización

- Toda petición lleva `Authorization: Bearer <token>`, emitido por Keycloak para el realm `novicebank`.
- El propietario de un recurso es el claim `sub` del token.
- Un recurso que existe pero pertenece a otro cliente responde **`404`**, igual que uno inexistente. Así no se revela qué identificadores existen.

| Situación | Respuesta |
|---|---|
| Sin token, token caducado o firma inválida | `401` con cabecera `WWW-Authenticate` |
| Token válido sin el rol necesario | `403` |

## Formato de los datos

- JSON en `camelCase`. Los campos sin valor se omiten en las respuestas.
- Identificadores: UUID en texto.
- Fechas en ISO 8601 y UTC: `2026-12-14T15:30:00Z`.
- **Importes como cadena de texto con su moneda:** `"amount": "150.00", "currency": "USD"`. Nunca números en coma flotante.
  - Monedas admitidas: `USD` y `EUR`, configurables.
  - Como máximo dos decimales, según ISO 4217 para esas monedas.
  - El importe debe ser mayor que cero.
- **Número de cuenta:** 12 dígitos, el último es un dígito de control calculado con el algoritmo de Luhn. Se generan aleatoriamente y son únicos.
  - Completo, solo en las cuentas del propio cliente (`/accounts`), porque lo necesita para recibir dinero.
  - Enmascarado (`********1234`) en el resto de respuestas: la contraparte en el extracto y el destino en las transferencias.
  - Nunca en la URL ni completo en los logs o en las trazas. Ver el [ADR 0015](../adr/0015-exposicion-minima-del-numero-de-cuenta.md).
- **Datos sensibles fuera de la URL.** Las URLs se registran en logs de acceso, proxies y trazas. Una consulta que necesite un dato sensible usa `POST` con el dato en el cuerpo, aunque no modifique nada.

## Cabecera `Idempotency-Key`

Es obligatoria en los `POST` que ejecutan una orden: abrir cuenta, depósito de demostración, transferencia y, desde la fase 4, la resolución de una revisión manual.

| Regla | Detalle |
|---|---|
| Formato | UUID generado por el cliente, uno por cada operación que quiera ejecutar |
| Ámbito | La clave es única por usuario (`sub`) y operación. Dos clientes pueden usar la misma sin interferir |
| Retención | 24 horas. Después la clave se purga y podría volver a ejecutarse |
| Qué se guarda | El resultado de la operación, del que se reconstruye la misma respuesta `2xx`, y una huella SHA-256 de la operación y del contenido de la petición |

| Situación | Respuesta |
|---|---|
| Clave nueva | Se ejecuta la operación |
| Misma clave y mismo contenido | Se devuelve la respuesta original con la cabecera `Idempotent-Replayed: true`. No se ejecuta nada |
| Misma clave y contenido distinto | `422` `IDEMPOTENCY_KEY_REUSED` |
| Misma clave con la primera petición aún en curso | La segunda espera hasta 5 s. Si la primera sigue sin terminar, `409` `IDEMPOTENCY_REQUEST_IN_PROGRESS` con `Retry-After: 1` |
| Sin clave | `400` `IDEMPOTENCY_KEY_MISSING` |
| Clave que no es un UUID | `400` `VALIDATION_FAILED` |

Los errores `4xx` y `5xx` **no consumen la clave**: la operación no se ejecutó, así que el cliente puede corregir y reintentar con la misma. La unicidad la garantiza una restricción en la base de datos, dentro de la misma transacción que la operación. El diseño completo está en el [ADR 0012](../adr/0012-idempotencia-en-la-capa-de-aplicacion.md).

## Errores (RFC 9457)

Todas las respuestas de error usan `Content-Type: application/problem+json`:

```json
{
  "type": "urn:novicebank:problem:validation-failed",
  "title": "Validation failed",
  "status": 400,
  "detail": "The request contains invalid fields.",
  "instance": "/api/v1/transfers",
  "code": "VALIDATION_FAILED",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "errors": [
    { "field": "amount", "message": "must be greater than 0" }
  ]
}
```

- `code` es el campo que deben usar los clientes. Es estable y está en mayúsculas.
- `type` deriva de `code`: `urn:novicebank:problem:` seguido del código en minúsculas y con guiones.
- `errors` solo aparece en los fallos de validación.
- `traceId` permite buscar la petición en Grafana. Aparece a partir de la fase 2, cuando se incorpora el trazado distribuido. Nunca se devuelven trazas de pila ni mensajes internos.

### Códigos comunes

| HTTP | `code` | Cuándo |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Campos ausentes, con formato incorrecto o fuera de rango |
| 400 | `MALFORMED_REQUEST` | El JSON no se puede leer |
| 400 | `IDEMPOTENCY_KEY_MISSING` | Falta `Idempotency-Key` en una orden |
| 401 | `UNAUTHENTICATED` | Token ausente o inválido |
| 403 | `FORBIDDEN` | Falta el rol necesario |
| 404 | `NOT_FOUND` | La ruta no existe |
| 405 | `METHOD_NOT_ALLOWED` | Método HTTP no admitido |
| 409 | `IDEMPOTENCY_REQUEST_IN_PROGRESS` | Petición duplicada todavía en curso |
| 422 | `IDEMPOTENCY_KEY_REUSED` | La clave ya se usó con otro contenido |
| 429 | `TOO_MANY_REQUESTS` | El usuario superó su límite de peticiones en el gateway. `Retry-After` indica cuántos segundos esperar ([ADR 0026](../adr/0026-limite-de-peticiones-por-usuario-en-el-gateway.md)) |
| 500 | `INTERNAL_ERROR` | Error no previsto |
| 503 | `SERVICE_UNAVAILABLE` | Una dependencia necesaria no responde |
| 504 | `GATEWAY_TIMEOUT` | El servicio no respondió a tiempo al gateway. La orden pudo ejecutarse: hay que consultar el resultado o repetir con la misma `Idempotency-Key` |

Cada caso de uso añade sus propios códigos de negocio, normalmente con `404` o `422`.

## Paginación por cursor

Se usa en listados que crecen sin límite: el extracto, el historial de transferencias y, desde la fase 4, la lista de revisión manual.

```text
GET /api/v1/accounts/{accountId}/entries?limit=20&cursor=eyJzIjoxMjB9
```

```json
{
  "items": [ ],
  "nextCursor": "eyJzIjo5OX0"
}
```

- `limit`: entre 1 y 100. Por defecto, 20.
- `cursor`: opaco para el cliente. Se omite en la primera página. Si no se puede leer, se responde `400` `VALIDATION_FAILED`.
- Cuando no hay más resultados, `nextCursor` no aparece.

## Trazabilidad

- Se propaga la cabecera W3C `traceparent`. Si el cliente no la envía, se genera en el primer servicio que recibe la petición.
- Los mensajes de Kafka llevan la misma traza en sus cabeceras, así que un flujo asíncrono completo aparece como una sola traza.
