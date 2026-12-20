# ADR 0029: Un hilo por tarea programada y llamadas en curso a la red sin esperar al lote

- **Estado:** Aceptado
- **Fecha:** 2026-12-19

## Contexto

Las pruebas de carga ([ADR 0028](0028-pruebas-de-carga-con-gatling.md)) lanzaron 20 transferencias interbancarias por segundo contra un simulador con fallos aleatorios: 10 % de `503`, 5 % de respuestas perdidas y 20 % de demoras de hasta 2 s. El 91 % no llegó a `COMPLETED` en 40 s. **Se paró todo el sistema, también las transferencias internas**, y tardó unos 4 minutos en recuperarse después de terminar la carga. No se perdió nada. Un volcado de hilos de transfer-service mostró dos causas.

**1. Todas las tareas programadas compartían un hilo.** Con los hilos virtuales activados, Spring Boot configura un `SimpleAsyncTaskScheduler`, que ejecuta todas las tareas `@Scheduled` de tipo *fixed delay* en su único hilo. transfer-service tiene seis:
- publicación del outbox;
- envío de pagos;
- conciliación;
- vigilancia de transferencias atascadas;
- dos purgas.

El despachador de pagos repite lotes mientras salgan llenos. Con la red lenta y pagos llegando sin parar, no soltaba el hilo. Mientras tanto el outbox no publicaba, las órdenes al libro mayor no salían y se congelaban todas las transferencias, internas incluidas.

**2. Cada lote esperaba a su llamada más lenta.** El despachador y el conciliador reclamaban 10 pagos, los enviaban en paralelo y esperaban a que terminaran todos antes de reclamar más. Una respuesta perdida tarda 3 s en agotar su timeout, y con estos fallos casi todos los lotes tenían una. El despachador procesaba unos 5 pagos por segundo, menos de lo que entraba.

## Decisión

- **Un hilo por tarea programada.** transfer-service define su propio `ThreadPoolTaskScheduler`, construido con el `ThreadPoolTaskSchedulerBuilder` de Spring Boot y con hilos virtuales. El tamaño se fija con `spring.task.scheduling.pool.size: 6`, uno por tarea. Una tarea lenta ya solo se retrasa a sí misma. *Fixed delay* sigue impidiendo que una tarea se solape consigo misma.
- **Llamadas en curso en vez de lotes.** `InFlightWork` (un semáforo y un hilo virtual por llamada) sustituye a `ConcurrentBatch`. En cada pasada, el despachador reclama tantos pagos como plazas libres tenga y vuelve sin esperar a que terminen. Cada llamada libera su plaza al acabar, y la pasada siguiente (cada 250 ms) la vuelve a ocupar. El conciliador hace lo mismo.
- **Plazas:** `novicebank.interbank.max-dispatches-in-flight: 15` para el envío y `max-queries-in-flight: 5` para la conciliación. Suman las 20 llamadas del bulkhead `clearingNetwork`, que comparten las dos tareas, así que ninguna se queda sin hueco por culpa de la otra.
- Como el conciliador ya no espera al lote, el caso de uso recibe una función a la que avisa de cada transferencia que pasa a `MANUAL_REVIEW`, y la línea `ALERT:` sale cuando termina esa consulta. Desaparece `ReconciliationRound`.
- `NetworkConcurrency` es un record de configuración de los casos de uso y vive en `application.port.in`: la regla de ArchUnit impide que la infraestructura dependa de `application.service`.

## Alternativas consideradas

- **Desactivar los hilos virtuales en el planificador:** Spring Boot usaría un `ThreadPoolTaskScheduler` de hilos de plataforma con `pool.size`, pero rompería con la decisión de usar hilos virtuales en todo el servicio para ahorrarse el ajuste de pools.
- **Pasar las tareas a *fixed rate*:** `SimpleAsyncTaskScheduler` las lanza en hilos nuevos, pero una tarea podría solaparse consigo misma y dos despachadores competirían por los mismos pagos dentro de un mismo proceso.
- **Limitar el despachador a un lote por pasada:** quita la monopolización, pero no el cuello de botella del lote. El outbox seguiría esperando hasta 3 s a que terminara cada lote.
- **Subir el tamaño del lote:** con 20 pagos por lote, el rendimiento seguiría limitado por la llamada más lenta: unos 7 pagos por segundo con estos fallos.

## Consecuencias

- **Con la misma carga y los mismos fallos:**
  - Todas las transferencias se completan dentro del plazo: p50 de 863 ms y p95 de 8,8 s. El p95 corresponde a las respuestas perdidas, que resuelve la conciliación a partir de los 5 s.
  - Nunca hay más de unas 20 transferencias en curso.
  - El outbox no acumula mensajes.
- **Si se añade una tarea programada a transfer-service, hay que subir `spring.task.scheduling.pool.size`.** Si no, compartirá hilo con otra y volverá el riesgo de que una retrase a la otra.
- Una llamada en curso puede seguir viva hasta que termina su timeout y sus reintentos (unos 10 s en el peor caso). El plazo de reclamo de 30 s sigue garantizando que nadie reclama un pago mientras su llamada está en marcha.
- account-service y notification-service mantienen el planificador por defecto. Sus tareas solo usan la base de datos, salvo el despachador de avisos, y en ese servicio un retraso solo afecta a las purgas.
