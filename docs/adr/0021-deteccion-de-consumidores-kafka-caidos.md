# ADR 0021: Detección de consumidores de Kafka caídos en 15 s

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

Cada partición de un topic la atiende un solo consumidor del grupo. Para saber cuáles siguen vivos, cada consumidor envía un heartbeat al broker cada 3 s (`heartbeat.interval.ms`) desde un hilo propio. Si el broker pasa `session.timeout.ms` sin recibirlo, expulsa al consumidor y reparte sus particiones entre los demás.

Con el valor por defecto, 45 s, la prueba en vivo de la fase 3 midió unos 44 s de retraso en una transferencia aceptada justo después de terminar de golpe una de las dos instancias de `account-service`: su orden estaba en una partición de la instancia muerta. La orden no se pierde, pero ese retraso contradice el objetivo de la fase, que el sistema siga funcionando cuando cae una instancia, y queda lejos de RNF-03.

Una parada ordenada no tiene este problema: el consumidor avisa al grupo de que se va y el reparto es inmediato.

## Decisión

- `session.timeout.ms` baja a 15 s en los consumidores de `account-service` y de `transfer-service`. `notification-service`, que llega en la fase 5, usa el mismo valor.
- `heartbeat.interval.ms` se queda en 3 s, por debajo del tercio del timeout que recomienda Kafka.
- `max.poll.interval.ms`, que controla cuánto puede tardar el procesamiento de un lote, no cambia.

## Alternativas consideradas

- **Mantener los 45 s y documentar el retraso:** el valor por defecto subió de 10 a 45 s en Kafka 3.0 para evitar expulsiones falsas por cortes de red breves en la nube. En local, y con heaps pequeños cuyas pausas de recolección duran milisegundos, ese riesgo no compensa casi un minuto de órdenes paradas.
- **Bajar a 10 s o menos:** acorta poco más la ventana y se acerca al mínimo del broker (6 s), donde una pausa o un pico de carga sí puede expulsar a un consumidor sano.
- **Protocolo de grupos nuevo (KIP-848):** el timeout pasa a configurarse en el broker. Es un cambio mayor que no aporta nada a este problema.

## Consecuencias

- Las particiones de una instancia muerta se reasignan en unos 15 s. `InstanceFailoverE2eIT` espera como mucho 30 s a que termine la transferencia aceptada tras la caída.
- Una pausa del proceso de más de 15 s expulsaría a un consumidor sano. Se reincorpora solo, con un reparto de particiones de más, y las órdenes siguen sin perderse gracias al inbox ([ADR 0016](0016-mecanismos-de-mensajeria-duplicados-por-servicio.md)).
- En producción se revisará este valor junto con los de Eureka ([ADR 0018](0018-descubrimiento-con-eureka-y-balanceo-en-el-cliente.md)).
