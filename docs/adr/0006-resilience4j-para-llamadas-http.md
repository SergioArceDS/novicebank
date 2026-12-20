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
- El circuit breaker envuelve al reintento, al revés que el orden por defecto de Resilience4j. Se configura con `circuit-breaker-aspect-order` y `retry-aspect-order`. Así, el circuito cuenta el resultado final de cada petición y no cada intento. Un circuito abierto corta la llamada antes de llegar al reintento.
- **Motivo del orden:** hay un circuit breaker por servicio, pero el balanceador reparte entre instancias. Con el orden por defecto, una instancia caída de dos, que Eureka aún anuncia, produce un 50 % de intentos fallidos. Eso abre el circuito aunque el reintento haya rescatado todas las peticiones en la instancia sana. Se comprobó en la fase 3: con el orden por defecto, 5 de 10 transferencias se quedaron sin validación previa. Con el circuit breaker por fuera, 20 de 20 recibieron su respuesta real.
- Los estados de los circuitos se exponen como métricas y en Actuator.
- **Ajuste con las pruebas de carga (fase 5):** el circuito `clearingNetwork` pasa a una ventana de 20 llamadas y 5 llamadas de prueba en `HALF_OPEN`. Con la ventana de 10, una red sana que pierde el 5 % de las respuestas abría el circuito varias veces por hora a 20 llamadas/s. El umbral, el mínimo de llamadas y la espera no cambian. Las medidas están en [`pruebas-de-carga.md`](../pruebas-de-carga.md).
