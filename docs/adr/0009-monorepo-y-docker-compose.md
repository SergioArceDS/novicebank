# ADR 0009: Monorepo, Docker Compose y sin Config Server

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

El sistema tiene seis aplicaciones y varias piezas de infraestructura (PostgreSQL, Kafka, Keycloak y observabilidad). Quien clone el repositorio debe poder levantarlo todo sin instalar nada más que Docker y un JDK.

## Decisión

- **Monorepo Maven:** un único repositorio Git, con un módulo y una imagen Docker por servicio. El POM raíz agrupa los módulos y fija los BOM; no contiene código.
- **Sin clases de dominio compartidas entre servicios.** Cada servicio define los mensajes que usa, y se validan contra los JSON Schema de `contracts/`.
- **Docker Compose** levanta toda la infraestructura, con versiones de imagen fijadas. Un perfil adicional levanta también los microservicios.
- **Maven Wrapper**, para no exigir Maven instalado.
- **Sin Spring Cloud Config Server:** la configuración vive en `application.yml` y se sobrescribe con variables de entorno.

## Alternativas consideradas

- **Un repositorio por servicio:** es lo habitual en equipos grandes, pero dificulta revisar el sistema completo y versionar cada fase con una sola etiqueta.
- **Config Server:** centraliza la configuración, pero añade un servicio que debe arrancar antes que los demás, sin beneficio con tan pocos servicios.

## Consecuencias

- Un solo `git clone` y un `docker compose up -d` bastan para tener el entorno.
- Cada servicio se compila, prueba y empaqueta por separado (`./mvnw -pl account-service verify`).
- La independencia de despliegue se mantiene: los servicios no comparten código de dominio ni base de datos.
