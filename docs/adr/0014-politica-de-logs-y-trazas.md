# ADR 0014: Política de logs y trazas distribuidas

- **Estado:** Aceptado
- **Fecha:** 2026-12-16

## Contexto

En la fase 1, account-service solo registraba los errores inesperados y la purga de claves de idempotencia. Bastaba porque toda operación de negocio deja rastro en el libro mayor y en `idempotency_record`, que son la auditoría del sistema.

La fase 2 introduce un flujo asíncrono entre dos servicios y Kafka. Sin trazas ni logs no hay forma de responder "¿qué le pasó a esta transferencia?". UC-05 exige además registrar los fallos de la validación previa, los eventos duplicados y las transferencias atascadas, y RNF-04 prohíbe registrar tokens, contraseñas y números de cuenta completos.

## Decisión

### Trazas

- Cada servicio exporta sus trazas por OTLP con `spring-boot-starter-opentelemetry`, el starter oficial de Spring Boot 4. El código usa Micrometer y nunca el SDK de OpenTelemetry directamente.
- En local se muestrea el 100 % de las peticiones y se envía al contenedor `observability` (Grafana con Tempo).
- Las respuestas de error incluyen `traceId`, para buscar la petición en Grafana.
- La traza viaja entre servicios en la cabecera `traceparent` de cada mensaje de Kafka. El outbox guarda el `traceparent` al encolar y el publicador lo restaura al enviar, para que la traza continúe aunque el envío ocurra después y en otro hilo.
- No se generan spans de los filtros de Spring Security ni de las ejecuciones de tareas programadas: cada consulta del outbox crearía una traza vacía varias veces por segundo.
- Las pruebas de integración usan `@AutoConfigureTracing` y desactivan solo el exportador OTLP. Spring Boot solo activa la propagación cuando la exportación está activa; sin esto, las pruebas no podrían comprobar que la traza cruza Kafka.

### Logs

| Nivel | Cuándo | Ejemplos |
|---|---|---|
| `ERROR` | Fallo inesperado o mensaje que no se pudo procesar | `500`, mensaje enviado al DLT |
| `WARN` | Degradación que el sistema manejó | Validación previa sin respuesta, espera de idempotencia agotada, transferencia atascada, reintento técnico |
| `INFO` | Cambio de estado de negocio, una vez por operación y después del commit | Cuenta abierta, depósito registrado, transferencia aceptada, completada o rechazada, mensaje duplicado descartado |
| `DEBUG` | Detalle para depurar | Respuesta repetida por idempotencia, lote de outbox publicado |

- **Solo identificadores y códigos de resultado:** `accountId`, `ledgerTransactionId`, `transferId`, `messageId`, `code`. Nunca números de cuenta completos, importes, conceptos (texto libre del cliente), tokens ni cuerpos de petición.
- **Los `4xx` no se registran.** Ya los recibe el cliente en la respuesta. Registrarlos permitiría a cualquiera llenar los logs con peticiones mal formadas.
- **El éxito se registra después del commit**, con una sincronización de la transacción. Un log escrito dentro de una transacción que luego se deshace contaría algo que no ocurrió.
- **Cada línea lleva `traceId` y `spanId`**, que Spring Boot añade automáticamente cuando hay trazado.
- **Formato:** texto legible en local y JSON (ECS) en contenedores, activado con `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`. Desde la fase 5 los logs también se envían a Loki por OTLP, con `trace_id` y `span_id` en cada línea ([ADR 0027](0027-logs-en-loki-y-dashboards-como-codigo.md)).

## Alternativas consideradas

- **Registrar cada petición y su cuerpo.** Facilita depurar, pero filtra datos personales y genera mucho ruido. Para eso están las trazas.
- **Logs en JSON también en local.** Son la opción correcta para una plataforma de logs, pero difíciles de leer en una consola. Se activan por variable de entorno.
- **Usar los logs como auditoría.** No dan garantías de durabilidad ni de integridad. La auditoría de NoviceBank es el libro mayor.
- **Configurar el SDK de OpenTelemetry o su agente Java.** El starter de Spring Boot cubre las mismas necesidades con menos configuración y sin un agente que añadir a cada imagen.

## Consecuencias

- Una transferencia completa, desde el `POST` hasta el evento final, aparecerá como una sola traza en Grafana.
- Cada servicio necesita una dependencia nueva y la configuración de su exportador OTLP.
- Al revisar código hay que comprobar que ningún log ni atributo de traza incluye datos sensibles.
