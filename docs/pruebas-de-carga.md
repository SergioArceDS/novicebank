# Pruebas de carga

Las pruebas de carga entran por el gateway con los usuarios de demostración, como un cliente real, y siguen cada transferencia hasta su estado final. Están escritas con Gatling en el módulo `load-tests`, que solo entra en el build con el perfil `load` ([ADR 0028](adr/0028-pruebas-de-carga-con-gatling.md)).

## Cómo ejecutarlas

1. Levanta la infraestructura (`docker compose up -d`) y empaqueta los servicios:

   ```
   ./mvnw -pl discovery-server,account-service,transfer-service,notification-service,clearing-network-simulator,api-gateway -am package -DskipTests
   ```

2. Arranca los servicios desde la raíz del repositorio, como en el README. Arranca el gateway con el límite de peticiones subido, porque toda la carga sale de dos usuarios:

   ```
   GATEWAY_RATE_LIMIT_CAPACITY=1000000 GATEWAY_TRANSFER_CREATION_LIMIT_CAPACITY=1000000 java -jar api-gateway/target/api-gateway-0.1.0-SNAPSHOT.jar
   ```

   Para probar con fallos en la red, arranca el simulador con sus porcentajes (RF-07.30):

   ```
   SIMULATOR_UNAVAILABLE_RATE=0.10 SIMULATOR_LOST_RESPONSE_RATE=0.05 SIMULATOR_DELAY_RATE=0.20 SIMULATOR_MAX_DELAY=2s java -jar clearing-network-simulator/target/clearing-network-simulator-0.1.0-SNAPSHOT.jar
   ```

3. Lanza una simulación:

   ```
   ./mvnw -Pload -pl load-tests test-compile gatling:test -Dgatling.simulationClass=com.novicebank.load.InterbankTransfersSimulation -Dload.rate=20
   ```

   El informe HTML queda en `load-tests/target/gatling/`. La consola muestra si se cumplió cada criterio (`[OK]` o `[KO]`), y Maven falla si alguno no se cumple.

| Simulación | Qué hace cada usuario virtual | Carga por defecto | Criterios |
|---|---|---|---|
| `AccountReadsSimulation` | Lista sus cuentas, consulta una y lee 20 movimientos | 20 usuarios/s | p95 < 300 ms, errores < 1 % |
| `InternalTransfersSimulation` | Transfiere 0,01 a la otra persona y espera a `COMPLETED` | 10 usuarios/s | creación p95 < 500 ms, errores < 1 %, sin liquidar a tiempo < 1 % |
| `InterbankTransfersSimulation` | Transfiere 0,01 a `ACMEBK01` y espera a `COMPLETED` | 5 usuarios/s | los mismos que la interna |

| Propiedad | Por defecto | Qué controla |
|---|---|---|
| `load.rate` | según la simulación | Usuarios nuevos por segundo en la meseta |
| `load.ramp-seconds` | 20 | Rampa desde 1 usuario/s |
| `load.steady-seconds` | 120 | Duración de la meseta |
| `load.settle-timeout-seconds` | 30 | Plazo para llegar a `COMPLETED`; pasado ese plazo, la transferencia cuenta como error |
| `load.p95-ms` | según la simulación | Límite del p95 (de las lecturas, o de la creación de la transferencia) |
| `load.max-failed-percent` | 1 | Porcentaje máximo de errores |

Durante la prueba, los dashboards de Grafana ([ADR 0027](adr/0027-logs-en-loki-y-dashboards-como-codigo.md)) muestran la latencia, el estado de los circuit breakers y las transferencias por estado.

## Resultados

Medidos el 2026-12-19 en un solo portátil (12 núcleos y 16 GB): Gatling, los siete procesos Java (dos instancias de account-service) y los contenedores. Sirven para comparar configuraciones entre sí, no como capacidad de producción. "Liquidación" es el tiempo desde el `202` hasta ver `COMPLETED`, consultando cada 200 ms.

### Sin fallos en la red

| Escenario | Carga | Peticiones/s | Resultado |
|---|---|---|---|
| Lecturas | 20 usuarios/s | 56 | p95 de 8 ms, sin errores |
| Internas | 10/s | 35 | creación p95 20 ms; liquidación p50 425 ms, p95 640 ms |
| Internas | 60/s | 202 | creación p95 20 ms; liquidación p95 438 ms |
| Internas | 100/s | 361 | creación p95 24 ms; liquidación p95 647 ms |
| Internas | 150/s | 748 | **saturado**: creación p95 653 ms; liquidación p95 3,9 s; sin errores |
| Interbancarias | 5/s | 24 | liquidación p50 643 ms, p95 1,07 s |
| Interbancarias | 60/s | 340 | liquidación p50 995 ms, p95 1,29 s |

- **El codo está entre 100 y 150 transferencias internas por segundo, y lo marca la CPU de la máquina** (93 % de uso a 150/s). Ningún pool de conexiones esperó: el pending de Hikari fue 0 en los tres servicios, y nunca se tardó más de 43 ms en obtener una conexión. PostgreSQL es el contenedor que más CPU consume.
- La liquidación de una transferencia interna está dominada por los dos saltos del outbox, que se consulta cada 250 ms, y no por el trabajo de cada servicio.

### Con fallos en la red

Interbancarias a 20/s con el simulador fallando: 10 % de `503`, 5 % de respuestas perdidas y 20 % de demoras de hasta 2 s.

| | Antes del ADR 0029 | Después |
|---|---|---|
| Sin `COMPLETED` en 40 s | 91 % | 0 % |
| Liquidación p50 / p95 | 40 s (el plazo) | 863 ms / 8,8 s |
| Transferencias en curso durante la carga | más de 1.000, creciendo | unas 20 |
| Mensajes del outbox sin publicar | más de 1.000 | casi 0 |
| Recuperación al terminar la carga | unos 4 minutos | inmediata |

Antes del arreglo, el despachador de pagos acaparaba el único hilo de las tareas programadas y el outbox dejaba de publicar, así que se paraban también las transferencias internas. Además, cada lote de envíos esperaba a su llamada más lenta. Las causas y la solución están en el [ADR 0029](adr/0029-planificador-por-tarea-y-llamadas-en-curso-a-la-red.md).

El p95 de 8,8 s corresponde a las respuestas perdidas: la transferencia queda en `CONFIRMATION_UNKNOWN` y la conciliación, que hace su primera consulta a los 5 s, la confirma.

### Caída completa de la red

Interbancarias a 10/s, con la red caída 20 s a mitad de la meseta (`PUT /admin/outage`). El estado del breaker se leyó cada segundo en `/actuator/circuitbreakers`.

| Momento | Qué pasó |
|---|---|
| +0 s | Empieza la caída |
| +2 s | El breaker `clearingNetwork` está `OPEN`. Solo 13 envíos llegaron a la red caída, con sus reintentos; los siguientes se cortan sin llamar a la red y la transferencia queda en `FUNDS_RESERVED` |
| +11 s | `HALF_OPEN`: las llamadas de prueba fallan y vuelve a `OPEN` |
| +20 s | Termina la caída |
| +23 s | `CLOSED` |
| +35 s | Los pagos aplazados (unos 180) ya están enviados |

En total, el breaker evitó 334 llamadas a una red caída. Todas las transferencias se completaron, con un máximo de 32 s. Tras la caída, la recuperación la marca sobre todo `dispatch-retry-delay` (10 s), el tiempo que espera un pago aplazado antes de reintentarse.

## Ajustes hechos con estos datos

| Valor | Antes | Ahora | Por qué |
|---|---|---|---|
| Planificador de transfer-service | 1 hilo para todas las tareas | 1 hilo por tarea (6) | Ver el ADR 0029 |
| Envío y conciliación | lotes de 10 que esperan a la llamada más lenta | hasta 15 envíos y 5 consultas en curso | Ver el ADR 0029 |
| `clearingNetwork`: `sliding-window-size` | 10 | 20 | Con una ventana de 10 llamadas y una red que pierde el 5 % de las respuestas, juntar 5 fallos tiene una probabilidad de unos 6·10⁻⁵ por llamada: a 20 llamadas/s, unas 4 aperturas falsas por hora. Con 20, hacen falta 10 fallos y la probabilidad baja a 1·10⁻⁸ |
| `clearingNetwork`: `permitted-number-of-calls-in-half-open-state` | 2 | 5 | Con 2 llamadas de prueba, una sola respuesta perdida (50 %) vuelve a abrir el circuito aunque la red esté sana. Con 5, hacen falta 3 fallos |

**Comprobación con los valores nuevos:**
- **La misma caída de 20 s:** el circuito se abrió a los 2 s y volvió a `CLOSED` 2 s después de recuperarse la red. Todas las transferencias se completaron, con un máximo de 32 s. Llegaron 22 envíos a la red caída, frente a 13 antes, porque la prueba de reapertura usa 5 llamadas.
- **Interbancarias a 20/s durante 2 minutos con fallos aleatorios:** 2.610 transferencias, ninguna fuera de plazo, liquidación p50 de 885 ms y p95 de 8,4 s. El circuito siguió `CLOSED` en las 30 muestras, con una tasa de fallos del 15 %.

**Sin cambios, porque los datos los respaldan:**
- **`minimum-number-of-calls: 5`**: con poco tráfico y todo fallando, el circuito se abre en seguida, como en la caída medida.
- **El umbral del 50 % y los 10 s de espera en `OPEN`**: la caída medida se detectó en 2 s y se recuperó en 3 s.
- **Timeouts:**
  - Con el sistema saturado (150/s), la petición más lenta tardó 825 ms: menos que el timeout de 1 s de transfer-service hacia account-service y muy lejos de los 5 s del gateway. No hubo ningún `504`.
  - Los 3 s del envío a la red cubren las demoras normales del simulador (hasta 2 s) y cortan las respuestas perdidas.
