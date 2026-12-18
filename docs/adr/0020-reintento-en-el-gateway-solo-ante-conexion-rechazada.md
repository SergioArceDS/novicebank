# ADR 0020: Reintento en el gateway solo para GET con conexión rechazada

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

Cuando una instancia de `account-service` muere de golpe, Eureka la sigue anunciando entre 15 y 25 s ([ADR 0018](0018-descubrimiento-con-eureka-y-balanceo-en-el-cliente.md)). En la prueba en vivo de la fase 3, durante esa ventana la mitad de las consultas que pasaban por el gateway recibían `503`, porque el balanceador las enviaba a la instancia muerta.

La regla del proyecto es un solo responsable de reintentar por llamada, y nunca reintentar un `POST` en el gateway ([ADR 0006](0006-resilience4j-para-llamadas-http.md)).

## Decisión

- El gateway reintenta **una vez** una petición `GET` cuya conexión fue **rechazada**. Es seguro porque la petición no llegó a ningún servicio.
- No se reintenta nunca un `POST` ni un timeout: en ambos casos el servicio pudo haber recibido la petición.
- Lo implementa un filtro propio, `RetryOnRefusedConnection`, que envuelve al filtro de balanceo. Así, el segundo intento pasa otra vez por el balanceador y va a otra instancia.

## Alternativas consideradas

- **Filtro `Retry` de Spring Cloud Gateway:** se descartó por dos motivos comprobados en la versión 5.1:
  - Compara las excepciones solo en el primer nivel. Una conexión rechazada llega envuelta en `ResourceAccessException`, así que configurar `ConnectException` no captura nada, y configurar `ResourceAccessException` captura también los timeouts.
  - Cuando el reintento lo dispara una excepción, no comprueba el método HTTP. Un `POST` que agota el tiempo se reintentaría.
- **No reintentar en el gateway:** el cliente recibiría `503` en la mitad de las consultas durante cada caída de instancia.
- **Reducir más los tiempos de Eureka:** acorta la ventana, pero no la elimina, y multiplica el tráfico hacia el registro.

## Consecuencias

- Con una instancia muerta y aún anunciada, todas las consultas por el gateway responden `200`. Se comprobó en vivo y lo cubren `InstanceFailoverIT` y `InstanceFailoverE2eIT`.
- Un `POST` que va a la instancia muerta responde `503`. El cliente puede repetirlo con la misma `Idempotency-Key`.
- El reintento también avanza el turno del round robin, así que mientras la instancia sigue anunciada casi cada consulta paga un rechazo de conexión, que es inmediato. Solo dura esa ventana y no justifica más complejidad.
- Si alguien invierte el orden de los filtros, el reintento volvería a la misma instancia. `InstanceFailoverIT` falla en ese caso.
