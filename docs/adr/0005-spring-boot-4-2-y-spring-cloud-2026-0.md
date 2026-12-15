# ADR 0005: Spring Boot 4.2 y Spring Cloud 2026.0

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

El proyecto empieza de cero en diciembre de 2026. Hay dos combinaciones oficiales vigentes:

| Combinación | Madurez |
|---|---|
| Spring Boot 4.1.3 con Spring Cloud 2025.1.5 (Oakwood) | Tercer parche de Boot 4.1 y quinto del tren de Spring Cloud |
| Spring Boot 4.2.0 con Spring Cloud 2026.0.0 (Paddington) | Primera versión GA, de noviembre de 2026 |

La primera tiene más rodaje, y por eso se valoró. Sin embargo, al revisar sus dependencias en Maven Central, `spring-cloud-circuitbreaker-resilience4j` 5.0.3 (la versión del tren 2025.1.5) depende de Resilience4j 2.3.0 y de su módulo `resilience4j-spring-boot3`, pensado para Spring Boot 3. En Spring Cloud 2026.0.0, `spring-cloud-circuitbreaker-resilience4j` 5.1.0 usa Resilience4j 2.4.0 y `resilience4j-spring-boot4`.

## Decisión

- Java 21, Spring Boot 4.2.0 y Spring Cloud 2026.0.0, importando el BOM de Spring Cloud.
- Las versiones de las librerías las gestionan los BOM de Boot y de Spring Cloud. Solo se declara versión explícita en lo que ninguno gestiona, como springdoc-openapi 3.3.0, compilado contra Boot 4.2.0.
- Se adoptarán los parches de la línea 4.2 a medida que salgan.

## Alternativas consideradas

- **Boot 4.1.3 con Spring Cloud 2025.1.5:** obligaría a forzar a mano las versiones de Resilience4j, que es justo el tipo de error que se quería evitar.
- **Java 25:** es LTS, pero el stack de referencia del autor es Java 21 y no se necesita ninguna característica nueva.

## Consecuencias

- Resilience4j se integra con su módulo para Boot 4 sin ajustes manuales.
- Al ser una versión reciente, puede aparecer algún error de la versión `.0`. Se mitiga con los parches y con la cobertura de pruebas de integración.
- La línea 4.2 tiene soporte durante más tiempo que la 4.1.
