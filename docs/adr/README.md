# Registro de decisiones de arquitectura (ADR)

Un ADR documenta una decisión importante: el contexto, lo que se eligió, las alternativas y sus consecuencias. No se editan una vez aceptados. Si una decisión cambia, se escribe un ADR nuevo que reemplaza al anterior y este se marca como `Reemplazado`.

| ADR | Decisión | Estado |
|---|---|---|
| [0001](0001-registrar-decisiones-con-adr.md) | Registrar las decisiones con ADR | Aceptado |
| [0002](0002-transferencia-interna-atomica-y-saga-interbancaria.md) | Transferencia interna atómica y saga solo para la interbancaria | Aceptado |
| [0003](0003-consultas-http-y-ordenes-por-kafka.md) | Consultas por HTTP, órdenes por Kafka con outbox e inbox | Aceptado |
| [0004](0004-keycloak-como-proveedor-de-identidad.md) | Keycloak como proveedor de identidad | Aceptado |
| [0005](0005-spring-boot-4-2-y-spring-cloud-2026-0.md) | Spring Boot 4.2 y Spring Cloud 2026.0 | Aceptado |
| [0006](0006-resilience4j-para-llamadas-http.md) | Resilience4j para las llamadas HTTP salientes | Aceptado |
| [0007](0007-gateway-web-mvc.md) | Spring Cloud Gateway sobre Web MVC | Aceptado |
| [0008](0008-hexagonal-selectiva-con-archunit.md) | Arquitectura hexagonal selectiva, verificada con ArchUnit | Aceptado |
| [0009](0009-monorepo-y-docker-compose.md) | Monorepo, Docker Compose y sin Config Server | Aceptado |
| [0010](0010-idioma-y-uso-del-repositorio.md) | Idioma del proyecto y uso del repositorio | Aceptado |
| [0011](0011-contrato-de-errores-y-paginacion.md) | Problem Details para errores y paginación por cursor | Aceptado |
| [0012](0012-idempotencia-en-la-capa-de-aplicacion.md) | Idempotencia de las órdenes HTTP en la capa de aplicación | Aceptado |
| [0013](0013-jpa-para-escrituras-y-sql-para-lecturas.md) | JPA para el modelo de escritura y SQL para las lecturas y PostgreSQL | Aceptado |
| [0014](0014-politica-de-logs-y-trazas.md) | Política de logs y trazas distribuidas | Aceptado |
| [0015](0015-exposicion-minima-del-numero-de-cuenta.md) | Exposición mínima del número de cuenta | Aceptado |
| [0016](0016-mecanismos-de-mensajeria-duplicados-por-servicio.md) | Idempotencia, outbox e inbox implementados en cada servicio | Aceptado |
| [0017](0017-contratos-de-mensajes-y-pruebas-de-punta-a-punta.md) | Contratos de mensajes con JSON Schema y pruebas de punta a punta con los jars empaquetados | Aceptado |
| [0018](0018-descubrimiento-con-eureka-y-balanceo-en-el-cliente.md) | Descubrimiento con Eureka y balanceo en el cliente | Aceptado |
| [0019](0019-responsabilidades-del-gateway-en-el-borde.md) | Responsabilidades del gateway en el borde | Aceptado |
| [0020](0020-reintento-en-el-gateway-solo-ante-conexion-rechazada.md) | Reintento en el gateway solo para GET con conexión rechazada | Aceptado |
| [0021](0021-deteccion-de-consumidores-kafka-caidos.md) | Detección de consumidores de Kafka caídos en 15 s | Aceptado |
| [0022](0022-avisos-por-correo-con-mailpit.md) | Avisos por correo con Mailpit y direcciones desde Keycloak | Aceptado |
| [0023](0023-simulador-de-la-red-interbancaria.md) | Simulador de la red interbancaria en memoria y con API de control para las pruebas | Aceptado |
| [0024](0024-instruccion-de-pago-interbancario.md) | Número de cuenta externo en una instrucción de pago temporal | Aceptado |
| [0025](0025-auditoria-de-la-resolucion-manual.md) | Resolución manual auditada en una tabla y contrastada con la red | Aceptado |
| [0026](0026-limite-de-peticiones-por-usuario-en-el-gateway.md) | Límite de peticiones por usuario en el gateway con un token bucket propio en memoria | Aceptado |
| [0027](0027-logs-en-loki-y-dashboards-como-codigo.md) | Logs en Loki por OTLP y dashboards como código | Aceptado |
| [0028](0028-pruebas-de-carga-con-gatling.md) | Pruebas de carga con Gatling en un perfil de Maven | Aceptado |
| [0029](0029-planificador-por-tarea-y-llamadas-en-curso-a-la-red.md) | Un hilo por tarea programada y llamadas en curso a la red sin esperar al lote | Aceptado |
| [0030](0030-imagenes-docker-y-sistema-completo-en-compose.md) | Un Dockerfile por servicio y el sistema completo en Compose | Aceptado |
