# ADR 0017: Contratos de mensajes con JSON Schema y pruebas de punta a punta con los jars empaquetados

- **Estado:** Aceptado
- **Fecha:** 2026-12-16

## Contexto

En la fase 2 dos servicios se comunican por Kafka sin compartir clases (sección 10 de la arquitectura). Hay dos riesgos:

- **Deriva del contrato.** Cada servicio prueba su lado con mensajes que escribe la propia prueba. Si el productor cambia un campo, o si la prueba del consumidor usa un mensaje distinto del real, las dos baterías siguen en verde aunque los servicios ya no se entiendan.
- **Fallos que solo aparecen con todo junto.** Por ejemplo, la traza que cruza HTTP, outbox y Kafka; la recuperación tras la caída de un servicio; o los bloqueos con miles de transferencias reales.

## Decisión

- **Un JSON Schema por mensaje en `contracts/kafka/`**, con el sobre común en `envelope.schema.json`. Las pruebas de integración de cada servicio validan contra el schema los mensajes que el servicio publica y los que la prueba le envía como consumidor. La validación usa `com.networknt:json-schema-validator` 3.x, solo en el ámbito de pruebas.
- **Módulo `e2e-tests`** que ejecuta los jars empaquetados como procesos. PostgreSQL, Kafka y Keycloak se arrancan con Testcontainers, a partir de los mismos scripts y el mismo realm de `infrastructure/`. Las contraseñas se generan en cada ejecución. Forma parte de `./mvnw verify` y del CI.

## Alternativas consideradas

- **Schema Registry con Avro.** Es la opción de producción, pero añade otra pieza de infraestructura y un formato binario más difícil de inspeccionar al aprender. Queda como extensión, como ya indica la arquitectura.
- **Contract testing con Spring Cloud Contract o Pact.** Resuelve lo mismo con más maquinaria: stubs generados, un broker de contratos y el ciclo de publicar y verificar. Con dos servicios en el mismo repositorio, un schema versionado junto al código basta.
- **Pruebas de punta a punta contra Docker Compose.** Dependen de que el entorno local esté levantado y usan puertos fijos, que chocan con el entorno del desarrollador. Testcontainers usa puertos aleatorios y no deja nada detrás.
- **Arrancar los dos servicios dentro de la JVM de la prueba.** Los dos tienen un `application.yml` y migraciones en `db/migration` en la raíz del classpath, así que se pisarían. Además, no permitiría simular la caída de un proceso.
- **Imágenes Docker de los servicios.** Es lo más fiel a producción, pero construir las imágenes en cada build es lento. Llegaron en la fase 6 para arrancar el sistema completo, pero las pruebas de punta a punta siguen con los jars por velocidad ([ADR 0030](0030-imagenes-docker-y-sistema-completo-en-compose.md)).

## Consecuencias

- Un cambio incompatible en un mensaje rompe las pruebas del servicio afectado antes de llegar a `main`. Ya ocurrió al introducirlo: el evento `InternalTransferPosted` que simulaban las pruebas de transfer-service no tenía los campos de los propietarios.
- `./mvnw verify` tarda más, porque arranca Keycloak y los dos servicios. Las pruebas de punta a punta son pocas y cubren lo que las de integración no pueden: flujos completos, concurrencia real, caídas y la traza única.
- El módulo `e2e-tests` depende de los dos servicios con todas sus dependencias excluidas. Solo sirve para que Maven los empaquete antes.
