# ADR 0027: Logs en Loki por OTLP y dashboards como código

- **Estado:** Aceptado
- **Fecha:** 2026-12-19

## Contexto

Desde la fase 2, cada servicio envía trazas y métricas por OTLP al contenedor `observability` (`grafana/otel-lgtm`). Los logs, en cambio, solo salían por la consola de cada proceso. El [ADR 0014](0014-politica-de-logs-y-trazas.md) dejó para la fase 5 su envío a Loki, junto con los dashboards.

Sin los logs en Loki, responder "¿qué le pasó a esta transferencia?" obliga a buscar en la consola de cada servicio. Y sin dashboards, el estado del sistema solo se ve escribiendo consultas a mano en Grafana.

## Decisión

### Logs

- **Por OTLP, igual que las trazas y las métricas.** Spring Boot 4 ya trae el exportador de logs. Falta el puente entre Logback y OpenTelemetry: el appender oficial `io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0`. Se usa la versión `2.34.0-alpha`, la que se compila contra la API de OpenTelemetry 1.68.0 que gestiona Spring Boot 4.2. La versión se fija en el `pom.xml` padre.
- **El appender se añade por código, no con `logback-spring.xml`** (`LogExportConfig` en cada servicio). Un `logback-spring.xml` sustituiría la configuración de consola de Spring Boot, y con ella el cambio a JSON (ECS) con `LOGGING_STRUCTURED_FORMAT_CONSOLE`. La consola queda igual que antes. El coste: las líneas anteriores a la creación del contexto de Spring no llegan a Loki, aunque siguen en la consola.
- **Correlación:** cada línea lleva `trace_id` y `span_id`, y el contenedor ya enlaza ese campo de Loki con Tempo. Desde un log se abre su traza, y desde una traza sus logs.
- **Qué servicios:** los cinco que ya exportaban trazas: gateway, account-service, transfer-service, notification-service y el simulador. discovery-server no exporta telemetría.
- **Configuración:** el destino se configura con `OTLP_LOGS_ENDPOINT` (por defecto `http://localhost:4318/v1/logs`) y la exportación se desactiva con `management.logging.export.otlp.enabled=false`. Las pruebas de integración y las de punta a punta la desactivan, como ya hacían con las trazas.
- El contenido de los logs no cambia: sigue la política del ADR 0014 (solo identificadores, nunca números de cuenta completos, direcciones ni tokens).

### Dashboards

- Viven en `infrastructure/grafana/dashboards/` como JSON. Compose los monta en el contenedor con un *provider* de Grafana (`infrastructure/grafana/provisioning/`), en la carpeta NoviceBank.
- Desde la interfaz se pueden mirar y explorar, pero no guardar: el repositorio es la fuente de verdad. Para cambiar un dashboard se edita el JSON y se reinicia el contenedor (`docker compose restart observability`). En Docker Desktop para Windows, Grafana no detecta los cambios del archivo montado mientras está en marcha.
- **Salud de los servicios** (`service-health.json`), filtrable por servicio:
  - peticiones por segundo;
  - porcentaje de `5xx`;
  - latencia p95;
  - estado de los circuit breakers;
  - retraso de los consumidores de Kafka;
  - memoria heap;
  - advertencias y errores desde Loki.
- **Negocio** (`business.json`):
  - transferencias aceptadas y estados que alcanzan;
  - revisiones manuales por plazo agotado y transferencias atascadas;
  - avisos por correo por resultado y avisos fallidos;
  - rechazos del límite de peticiones;
  - líneas `ALERT:`.

### Métricas que hacían falta

- **Latencia p95:** Micrometer no publica el histograma de latencias si no se pide. Cada servicio declara ocho límites fijos para `http.server.requests` (de 25 ms a 5 s, en `management.metrics.distribution.slo`). Bastan para un p95 aproximado con `histogram_quantile` y añaden pocas series, a diferencia del histograma completo de Micrometer.
- **Contadores registrados al arrancar:** Prometheus no puede calcular el `increase()` de un contador cuya serie aparece ya con valor. Por eso `notifications.failed` se registra al arrancar para los cuatro tipos de aviso, y el gateway crea `gateway.rate_limit.rejected{limit}` con los límites `general` y `transfer-creation`. Este contador sustituye a la métrica de `http.server.requests` con `status=429` que proponía el [ADR 0026](0026-limite-de-peticiones-por-usuario-en-el-gateway.md), y además indica qué límite saltó.
- **Transferencias por estado desde los logs:** los cambios de estado salen de las líneas `Transfer <id> accepted as PENDING` y `Transfer <id> is now <ESTADO>` de transfer-service, contadas en Loki. Esos textos ya son estables, porque las pruebas de punta a punta dependen de ellos. Así no hace falta llevar un contador a cada punto donde cambia el estado de una transferencia.

## Alternativas consideradas

- **`logback-spring.xml` con el appender:** captura también los logs del arranque, pero hay que reproducir a mano la elección entre consola de texto y JSON que hace Spring Boot.
- **Recoger la salida de los procesos con el colector de OpenTelemetry o Promtail:** no añade dependencias a los servicios. Pero en local los servicios corren fuera de Docker, y habría que montar sus archivos de log en el contenedor. Además, la correlación con las trazas dependería de leer el texto de cada línea.
- **Appender de Loki (`loki4j`):** envía directamente a Loki. Es otra dependencia, otro protocolo y otra configuración, cuando el resto de la telemetría ya va por OTLP.
- **Un contador de transferencias por estado:** sería la fuente más precisa, pero obliga a tocar todos los servicios de aplicación que cambian el estado. Las líneas de log ya existen y son estables.
- **Crear los dashboards a mano en Grafana:** se pierden cada vez que se recrea el contenedor, y no quedan revisados en el repositorio.

## Consecuencias

- Cada servicio suma tres jars a su imagen: el appender, `opentelemetry-instrumentation-api` y `opentelemetry-instrumentation-api-incubator`.
- El appender es único por JVM. En las pruebas, varios contextos de Spring comparten JVM, así que `LogExportIT` lo vuelve a enlazar con su contexto antes de comprobar la exportación.
- **Limitaciones de los paneles:**
  - Las cifras del periodo que salen de contadores de Prometheus son aproximadas: `increase()` extrapola en los extremos del periodo.
  - Los paneles de Loki dependen del texto de los logs. Si cambia una línea de estado, hay que actualizar el dashboard además de las pruebas de punta a punta.
- La telemetría local no tiene volumen persistente: se pierde al recrear el contenedor `observability`. Es suficiente para desarrollo, no para producción (fase 6).
