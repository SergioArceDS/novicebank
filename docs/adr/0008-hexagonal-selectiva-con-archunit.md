# ADR 0008: Arquitectura hexagonal selectiva, verificada con ArchUnit

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

La arquitectura hexagonal aísla las reglas de negocio de los frameworks y de la infraestructura. Aporta valor cuando hay reglas que proteger, y añade archivos y capas sin beneficio cuando un servicio solo transporta datos.

## Decisión

- `account-service` y `transfer-service` siguen arquitectura hexagonal:
  - `domain`: agregados, value objects y reglas. Java puro, sin Spring ni JPA.
  - `application`: puertos de entrada (`port.in`), puertos de salida (`port.out`) y servicios que implementan los casos de uso. Aquí viven los límites transaccionales.
  - `infrastructure`: adaptadores de entrada (REST, consumidores de Kafka, tareas programadas), adaptadores de salida (JPA, outbox, clientes HTTP) y configuración.
- Las entidades JPA son distintas de los objetos de dominio, y un mapper traduce entre ambos.
- **ArchUnit** hace fallar el build si `domain` depende de Spring, Jakarta Persistence o de otra capa, o si `application` depende de `infrastructure`.
- `notification-service`, `api-gateway`, `discovery-server` y `clearing-network-simulator` usan una estructura simple por capas.

## Alternativas consideradas

- **Hexagonal en todos los servicios:** daría uniformidad, pero obligaría a crear puertos y adaptadores en servicios sin reglas de negocio.
- **Capas clásicas en todos:** menos código, pero las reglas del dinero quedarían mezcladas con JPA y con HTTP.

## Consecuencias

- El dominio se prueba con tests unitarios rápidos, sin Spring.
- Hay más clases (entidad JPA, objeto de dominio y mapper), un coste aceptado en los dos servicios críticos.
- Las reglas de arquitectura se comprueban en cada build, no dependen de la disciplina de quien programa.
