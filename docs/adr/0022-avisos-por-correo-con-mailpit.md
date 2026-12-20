# ADR 0022: Avisos por correo con Mailpit y direcciones desde Keycloak

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

El diseño inicial de `notification-service` era una bandeja de avisos consultable por API. Al especificar UC-10 se vio que, sin frontend, esa bandeja repetía casi todo lo que ya ofrece la consulta de transferencias (UC-06): el cliente seguía teniendo que preguntar. Lo que distingue a una notificación es que el sistema avisa sin que el cliente pregunte.

Enviar correos plantea tres preguntas: con qué servidor, de dónde sale la dirección del cliente y qué garantía de entrega se puede dar.

## Decisión

- **El canal es el correo.** `notification-service` consume `transfer.events.v1` y envía un correo por cada aviso. No tiene API pública: solo Actuator.
- **En local, el servidor es Mailpit**, en Docker Compose. Recibe por SMTP, no envía nada fuera del equipo y muestra los correos en una web. Las pruebas los comprueban con su API HTTP.
- **La dirección se obtiene de Keycloak**, con la API de administración y una cuenta de servicio propia (*client credentials*) que solo tiene el rol `view-users`. Se guarda en una caché en memoria de 10 minutos.
- **El token de esa cuenta solo lleva lo necesario.** El cliente tiene desactivado *full scope allowed* y solo los scopes `basic`, `roles` y `kc-admin-api`. Desde Keycloak 26.8, la API de administración rechaza con `401` los tokens que no tienen su URL como audiencia, y ese scope es el que la añade.
- **El envío lo hace un despachador**, no el consumidor. El consumidor guarda los avisos como `PENDING` junto con la inbox, y el despachador los reclama con `FOR UPDATE SKIP LOCKED`, los envía y reintenta con backoff.
- **Texto plano en inglés**, sin motor de plantillas. Solo cuatro avisos, todos de transferencias.
- **Dependencia nueva:** `spring-boot-starter-mail`, el cliente SMTP de Spring Boot. El token de la cuenta de servicio se pide con `RestClient` (`spring-boot-starter-restclient`, que ya usa transfer-service), sin el cliente OAuth2 de Spring Security: el *client credentials* es una sola petición y así el servicio no carga una cadena de filtros que no necesita.

## Alternativas consideradas

- **Bandeja consultable por API:** se descartó por duplicar UC-06 sin aportar el aviso activo.
- **Correo en los eventos:** evitaría llamar a Keycloak, pero copiaría datos personales en Kafka, en sus réplicas y en cada consumidor, y los eventos se conservan días.
- **Tabla propia de contactos en notification-service:** no hay ningún momento en que se pueda rellenar sin un `customer-service`, que la v1 no tiene ([arquitectura, sección 3](../arquitectura.md#3-componentes)).
- **Enviar desde el consumidor de Kafka:** un servidor de correo lento bloquearía la partición, y un fallo obligaría a reprocesar el mensaje entero.
- **GreenMail para las pruebas:** funciona dentro de la JVM, pero añade una dependencia. Mailpit ya está en Compose y se usa igual en Testcontainers.
- **Un proveedor real (SES, SendGrid):** se pensó para un despliegue en AWS. La fase 6 acabó siendo contenedores, sin Kubernetes ni AWS ([ADR 0030](0030-imagenes-docker-y-sistema-completo-en-compose.md)). Cambiar Mailpit por otro servidor SMTP es solo configuración.

## Consecuencias

- **Entrega al menos una vez.** Si el proceso cae después de que el servidor acepte un correo y antes de marcarlo `SENT`, el correo se repite. SMTP no permite hacerlo mejor sin la colaboración del servidor.
- Las caídas de notification-service, Keycloak o el servidor de correo retrasan los avisos, pero nunca afectan a una transferencia.
- Aparece la autenticación entre servicios sin usuario, con una cuenta de servicio de permisos mínimos.
- Ninguna dirección de correo pasa por Kafka ni aparece en logs o trazas.
- Los usuarios de demostración tienen un `id` fijo en el realm. El Keycloak local no guarda datos fuera del contenedor, y cambiar su configuración obliga a recrearlo: con ids generados, alice y bob recibirían un `sub` nuevo y sus cuentas locales quedarían huérfanas.
