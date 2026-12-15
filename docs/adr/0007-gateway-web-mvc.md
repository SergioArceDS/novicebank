# ADR 0007: Spring Cloud Gateway sobre Web MVC

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

Spring Cloud Gateway 5 ofrece dos variantes: una reactiva, sobre WebFlux y Netty, y otra sobre Web MVC y servlets. El resto de servicios usan Spring MVC.

## Decisión

- Se usa `spring-cloud-starter-gateway-server-webmvc`, con virtual threads activados.
- La configuración usa el espacio de nombres de Gateway 5: `spring.cloud.gateway.server.webmvc.*`.
- El gateway valida el JWT, elimina las cabeceras de identidad que envíe el cliente, aplica CORS, timeouts y límite de peticiones. No contiene lógica de negocio.
- Las rutas usan `lb://nombre-servicio`, resueltas con Eureka y Spring Cloud LoadBalancer.

## Alternativas consideradas

- **Gateway sobre WebFlux:** tiene la integración más madura con Redis para el límite de peticiones. A cambio, obliga a aprender programación reactiva solo para este componente, y su depuración es más difícil.

## Consecuencias

- Todo el proyecto usa un único modelo de programación, bloqueante y con virtual threads.
- El límite de peticiones se implementará con un filtro compatible con Web MVC en la fase 5. Antes se validará la opción concreta con una prueba de concepto.
