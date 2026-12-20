# ADR 0026: Límite de peticiones por usuario en el gateway con un token bucket propio en memoria

- **Estado:** Aceptado
- **Fecha:** 2026-12-19

## Contexto

El [ADR 0007](0007-gateway-web-mvc.md) dejó el límite de peticiones para la fase 5 y pidió validar antes la opción con una prueba de concepto. El límite tiene dos objetivos:

- Proteger los servicios de un cliente que repite peticiones sin control, por ejemplo un bucle de consultas.
- Frenar la enumeración de cuentas que permite la validación previa ([ADR 0015](0015-exposicion-minima-del-numero-de-cuenta.md)).

La validación previa (`POST /api/v1/transfer-eligibility-checks`) no se expone en el gateway ([ADR 0019](0019-responsabilidades-del-gateway-en-el-borde.md)). Un cliente solo la provoca al crear una transferencia, así que el límite estricto tiene que aplicarse a `POST /api/v1/transfers`.

Hay un solo gateway. Las réplicas en Kubernetes llegan en la fase 6.

### Prueba de concepto

Spring Cloud Gateway 5.1 sobre Web MVC trae `Bucket4jFilterFunctions.rateLimit`. Al revisarlo se vio que:

- Necesita un `AsyncProxyManager`, que es la API distribuida de Bucket4j. Para tenerlo en memoria hacen falta tres dependencias: `bucket4j-core`, `bucket4j-caffeine` y `caffeine`.
- Al rechazar una petición responde con el código configurado y la cabecera `X-RateLimit-Remaining`, pero sin cuerpo y sin `Retry-After`. Para cumplir el contrato de errores ([ADR 0011](0011-contrato-de-errores-y-paginacion.md)) habría que envolver su respuesta.

## Decisión

- **Algoritmo:** un *token bucket* propio, implementado como GCRA en `RateLimiter`. Por cada usuario guarda un solo número, el instante en que su cubo volvería a estar lleno, y lo actualiza con `compareAndSet`, sin bloqueos. El tiempo viene de un `Clock`, de modo que las pruebas lo controlan.
- **Clave:** el `sub` del JWT ya validado. Las peticiones sin autenticar no llegan a las rutas: Spring Security las rechaza antes con `401`.
- **Límites por defecto:**

| Límite | Rutas | Capacidad | Variables |
|---|---|---|---|
| General | Todas las rutas de la API | 120 peticiones por minuto | `GATEWAY_RATE_LIMIT_CAPACITY`, `GATEWAY_RATE_LIMIT_PERIOD` |
| Creación de transferencias | `POST /api/v1/transfers` | 10 por minuto | `GATEWAY_TRANSFER_CREATION_LIMIT_CAPACITY`, `GATEWAY_TRANSFER_CREATION_LIMIT_PERIOD` |

- Crear una transferencia consume de los dos límites. Se comprueba primero el estricto, y una petición rechazada no consume.
- El cubo se rellena de forma continua: con 10 por minuto, un hueco cada 6 s, con ráfagas de hasta 10. Con 120 por minuto queda margen para consultar cada segundo una transferencia `PENDING`, como sugiere su `Retry-After: 1`.
- **Respuesta:** `429 TOO_MANY_REQUESTS` con Problem Details, `traceId` y `Retry-After` en segundos enteros, redondeado hacia arriba. La petición rechazada no llega al servicio.
- **Memoria:** una vez por periodo se borran los cubos que ya están llenos, porque son iguales a uno nuevo. La memoria queda acotada por los usuarios activos en el último periodo.
- El filtro va primero en cada ruta, antes del reintento y del balanceo.

## Alternativas consideradas

- **Filtro Bucket4j del gateway:** es una librería probada y pasa a Redis cambiando el `ProxyManager`. Pero añade tres dependencias y habría que envolver su respuesta para devolver Problem Details y `Retry-After`. Con un solo gateway, su ventaja (repartir los contadores) todavía no hace falta.
- **Redis desde ahora:** comparte los contadores entre réplicas, pero hoy solo hay una. Sería otra pieza de infraestructura que vigilar solo para esto.
- **Límite por IP:** no distingue a varios usuarios detrás de la misma NAT, y el gateway no confía en `X-Forwarded-For` (ADR 0019). El `sub` identifica al cliente sin depender de la red.
- **Ventana fija por minuto:** es más simple, pero permite el doble de peticiones en el cambio de ventana y obliga a un `Retry-After` que espera la ventana entera.

## Consecuencias

- Los contadores se pierden al reiniciar el gateway, y cada réplica tendrá los suyos. En la fase 6, con varias réplicas, habrá que compartirlos (Redis) o dividir los límites entre el número de réplicas. Solo cambia el almacén: el filtro y la respuesta se mantienen.
- La enumeración de cuentas queda en 10 intentos por minuto y usuario. Un atacante con muchas cuentas de usuario podría repartir los intentos, pero cada una tiene que autenticarse en Keycloak.
- Las pruebas de punta a punta, que lanzan cientos de transferencias con el mismo usuario, arrancan el gateway con límites muy altos. El `429` se prueba en las pruebas de integración del gateway (`RateLimitIT`).
- Cada rechazo suma en el contador `gateway.rate_limit.rejected`, con la etiqueta `limit` (`general` o `transfer-creation`). Se registra al arrancar para que Prometheus cuente bien el primer rechazo ([ADR 0027](0027-logs-en-loki-y-dashboards-como-codigo.md)).
