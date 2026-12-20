# ADR 0028: Pruebas de carga con Gatling en un perfil de Maven

- **Estado:** Aceptado
- **Fecha:** 2026-12-19

## Contexto

La fase 5 cierra con pruebas de carga. Tienen tres objetivos: medir cuánto aguanta el sistema en local, ver cómo se comportan la saga interbancaria y el circuit breaker `clearingNetwork` cuando la red falla, y ajustar con datos los timeouts y los valores de resiliencia que hasta ahora eran iniciales ([arquitectura, sección 8](../arquitectura.md#8-resiliencia)).

Las pruebas necesitan el sistema completo en marcha, entrar por el gateway con tokens de Keycloak y seguir cada transferencia hasta su estado final, porque la mayor parte del trabajo es asíncrona.

## Decisión

- **Gatling con su DSL de Java**, en el módulo `load-tests`. Las simulaciones se escriben en Java, como el resto del repositorio, y Gatling genera un informe HTML con percentiles por petición y por grupo. Se usan `gatling-charts-highcharts` 3.17.0 y `gatling-maven-plugin` 4.23.0.
- **Fuera del build normal.** El módulo solo entra en el reactor con el perfil `load` del `pom.xml` padre. `./mvnw verify` no cambia, y las simulaciones se lanzan a mano contra el sistema ya en marcha:

  ```
  ./mvnw -Pload -pl load-tests test-compile gatling:test -Dgatling.simulationClass=com.novicebank.load.InternalTransfersSimulation
  ```

- **Tres simulaciones**, con un modelo abierto (usuarios nuevos por segundo, con rampa y meseta):
  - `AccountReadsSimulation`: lista de cuentas, detalle y extracto.
  - `InternalTransfersSimulation`: transferencias de 0,01 entre alice y bob, en los dos sentidos para que los saldos no se agoten.
  - `InterbankTransfersSimulation`: transferencias de 0,01 a `ACMEBK01`, a cuentas que el simulador acepta.
- **Liquidación medida de punta a punta.** Tras el `202`, cada transferencia se consulta cada 200 ms hasta un estado final, dentro del grupo `Settle transfer`. El informe muestra la duración del grupo (`useGroupDurationMetric` en `gatling.conf`).
- **Criterios de éxito con `slos(...)`**, que sustituyen a las `assertions` obsoletas desde Gatling 3.17: p95 de la creación, porcentaje de errores global y porcentaje de transferencias que no llegan a `COMPLETED` dentro del plazo (`load.settle-timeout-seconds`). Gatling solo evalúa la duración de un grupo en su versión Enterprise, así que el plazo de liquidación hace de límite.
- **Solo con alice y bob.** Los tokens se piden con el flujo de contraseña de `novicebank-cli` y se renuevan cada minuto en segundo plano. Antes de empezar, la simulación hace un depósito de demostración en las cuentas con menos de 500,00.
- **Conexiones compartidas** (`shareConnections()`). Con conexiones por usuario virtual, Windows agotaba los puertos efímeros del cliente a partir de unos 150 usuarios/s (`BindException`), y el informe mostraba errores que no eran del sistema.
- **Parámetros** por propiedades del sistema: `load.rate`, `load.ramp-seconds`, `load.steady-seconds`, `load.settle-timeout-seconds`, `load.p95-ms`, `load.max-failed-percent`, `load.gateway-url` y `load.issuer-url`. La contraseña de los usuarios de demostración se lee de `NOVICEBANK_DEMO_PASSWORD` o del `.env`.

## Alternativas consideradas

- **k6 en Docker:** no toca Maven y puede enviar sus métricas a Prometheus. Pero las simulaciones serían JavaScript en un repositorio pensado para aprender backend en Java.
- **JMeter:** los planes de prueba son XML editados con una interfaz gráfica y se revisan mal en un pull request.
- **Módulo fuera del reactor, con su propio `pom.xml`:** queda más aislado, pero no hereda las versiones gestionadas por el padre (Jackson, JUnit), que la preparación de datos también usa.
- **Crear usuarios de carga en Keycloak:** repartiría los bloqueos entre más cuentas y se parecería más a la carga real, pero añade preparación y datos que limpiar. Con alice y bob la carga se concentra en pocas filas de saldo, el caso más exigente para el bloqueo pesimista del libro mayor.

## Consecuencias

- **El límite de peticiones del gateway hay que subirlo** al arrancarlo para una prueba (`GATEWAY_RATE_LIMIT_CAPACITY` y `GATEWAY_TRANSFER_CREATION_LIMIT_CAPACITY`). Si no, lo que se mide son respuestas `429`.
- **Los fallos de la red se configuran al arrancar el simulador** (`SIMULATOR_UNAVAILABLE_RATE`, `SIMULATOR_LOST_RESPONSE_RATE`, `SIMULATOR_DELAY_RATE` y `SIMULATOR_MAX_DELAY`, RF-07.30). Una caída completa se provoca con su API de control.
- **Las cifras dependen de la máquina.** Gatling, los servicios y los contenedores comparten CPU, así que sirven para comparar configuraciones entre sí, no como capacidad de producción. Los resultados y el procedimiento están en [`pruebas-de-carga.md`](../pruebas-de-carga.md).
- Las pruebas de carga encontraron dos defectos de transfer-service, corregidos en el [ADR 0029](0029-planificador-por-tarea-y-llamadas-en-curso-a-la-red.md).
- Dependencias nuevas, solo en el módulo `load-tests` y en ámbito de prueba: Gatling y lo que arrastra (Scala, Netty, Jackson 2).
