# ADR 0006: Resilience4j para las llamadas HTTP salientes

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

`transfer-service` hace llamadas HTTP a `account-service` y a una red interbancaria externa. Cualquiera de las dos puede tardar, fallar o quedarse sin responder. Sin protección, los hilos se quedan esperando y el fallo se propaga en cascada.

Spring Framework 7 incluye `@Retryable` y `@ConcurrencyLimit` de forma nativa, pero no ofrece circuit breaker.

## Decisión

- Toda llamada HTTP saliente tiene un timeout de conexión y de respuesta explícitos en el cliente.
- Se usa **Resilience4j** para circuit breaker, reintento y bulkhead, mediante sus anotaciones y la configuración por instancia en `application.yml`.
- Solo se reintentan fallos transitorios (errores de conexión, timeouts y `5xx` concretos), con backoff exponencial y jitter. Un `4xx` nunca se reintenta.
- Un `POST` a la red externa solo se reintenta porque lleva una referencia idempotente (`transferId`).
- En los consumidores de Kafka no se usa Resilience4j, sino el `DefaultErrorHandler` de Spring Kafka con backoff y dead-letter topic.

## Alternativas consideradas

- **`@Retryable` nativo de Spring Framework 7 más otra librería para el circuit breaker:** dos mecanismos distintos para un mismo problema harían confusa la composición entre patrones.
- **Abstracción `CircuitBreakerFactory` de Spring Cloud:** permite cambiar de implementación, pero oculta la configuración de Resilience4j, que es justo lo que se quiere mostrar.

## Consecuencias

- Hay un solo responsable de reintentar en cada llamada. El gateway no reintenta peticiones `POST`.
- El orden de composición es el de Resilience4j: el reintento envuelve al circuit breaker, y este al bulkhead. Un circuito abierto no se reintenta.
- Los estados de los circuitos se exponen como métricas y en Actuator.
