# ADR 0018: Descubrimiento con Eureka y balanceo en el cliente

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

En la fase 3, `account-service` pasa a tener dos instancias, y tanto `transfer-service` como el gateway deben repartir las peticiones entre ellas sin conocer sus direcciones. Spring Cloud ofrece Eureka como registro y Spring Cloud LoadBalancer como balanceador en el cliente.

Con los valores por defecto de Eureka, pensados para producción, una instancia que muere sigue anunciándose durante minutos, y una instancia recién arrancada tarda hasta 30 s en aparecer como disponible. En un entorno local en el que se tiran instancias a propósito, esos tiempos hacen el comportamiento imposible de observar.

## Decisión

### Registro

- `discovery-server` es un servidor Eureka que no se registra a sí mismo. La *self-preservation* está desactivada y la limpieza de instancias caducadas y la caché de respuestas se ejecutan cada 5 s.
- Cada cliente envía un heartbeat cada 5 s, caduca a los 15 s y descarga el registro cada 5 s.
- El estado en Eureka refleja la salud real (`healthcheck.enabled`), y se replica cada 5 s (`instance-info-replication-interval-seconds`). Si un servicio pierde su base de datos, aparece `DOWN` y deja de recibir tráfico.
- Las instancias se registran con `initial-status: STARTING`. Con el valor por defecto, `UP`, Eureka anunciaba cada instancia antes de que Tomcat terminara de arrancar, y el health check la corregía a `DOWN` unos milisegundos después. El gateway llegó a quedarse sin instancias de `transfer-service` durante esa ventana.
- `hostname` e `instance-id` son explícitos (`localhost:nombre:puerto`). Sin ellos, en Windows con Docker Desktop el registro usaba `host.docker.internal`. Se cambian con `EUREKA_INSTANCE_HOSTNAME` al desplegar en contenedores.
- `account-service` solo se registra (`fetch-registry: false`), porque no llama a ningún otro servicio.

### Balanceo

- `transfer-service` llama a `http://account-service` y un interceptor de LoadBalancer, añadido solo a ese `RestClient`, sustituye el nombre por una instancia en cada petición (round robin).
- El gateway usa el filtro `lb(serviceId)` de Spring Cloud Gateway.
- La caché de LoadBalancer está desactivada en ambos. El cliente Eureka ya guarda una copia local del registro, refrescada cada 5 s; una segunda caché solo prolongaría el tiempo en que una instancia muerta recibe tráfico.
- Si no hay ninguna instancia registrada, la validación previa de `transfer-service` se trata como "no disponible" (la transferencia queda `PENDING`) y el gateway responde `503`.

## Alternativas consideradas

- **Valores por defecto de Eureka:** adecuados para un registro con cientos de instancias y particiones de red reales. En local, la *self-preservation* mantendría instancias muertas durante minutos.
- **`@LoadBalanced` sobre un `RestClient.Builder`:** obliga a declarar un builder propio que sustituye al de Spring Boot. El cliente Eureka lo usaría también para hablar con el registro, y dejaría de funcionar. Además se perderían los timeouts, el reenvío del token y la traza configurados en el builder de Boot.
- **Caché de LoadBalancer con Caffeine:** es lo que recomienda Spring Cloud en producción, pero añade una dependencia para cachear algo que el cliente Eureka ya cachea.
- **Descubrimiento de Kubernetes:** se pensó para la fase 6, con Eureka desactivado por un perfil. La fase 6 acabó siendo contenedores, sin Kubernetes ni AWS ([ADR 0030](0030-imagenes-docker-y-sistema-completo-en-compose.md)).

## Consecuencias

- Una instancia que muere de golpe sigue anunciada entre 15 y 25 s. Esa ventana la cubren los reintentos de la validación previa ([ADR 0006](0006-resilience4j-para-llamadas-http.md)) y el reintento de `GET` en el gateway ([ADR 0020](0020-reintento-en-el-gateway-solo-ante-conexion-rechazada.md)).
- Una instancia aparece disponible unos 5 s después de estar lista.
- Desactivar la caché a propósito hace que el primer uso del balanceador registre un `WARN` "LoadBalancerCacheManager not available". Es un aviso esperado, así que el logger que lo emite (`ServiceInstanceListSupplierBuilder`) se sube a `ERROR` en `transfer-service` y en el gateway.
- Los valores son de desarrollo. En producción se revisarán los intervalos y se reactivará la *self-preservation*.
