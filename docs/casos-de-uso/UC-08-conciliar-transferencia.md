# UC-08: Conciliar una transferencia sin confirmar

| | |
|---|---|
| **Actor** | Sistema (conciliador de transfer-service) |
| **Fase** | 4 |
| **Servicios** | transfer-service y clearing-network-simulator |
| **Endpoints** | `GET /payments/{reference}` y `POST /payments` en la red |
| **Mensajes** | `CaptureFunds` y `ReleaseFunds` |

## Objetivo

Cuando la red no responde a tiempo, NoviceBank no sabe si el pago se hizo. Liberar los fondos podría pagar dos veces: el cliente recuperaría el dinero y el destinatario también lo habría recibido. Capturarlos podría cobrar un pago que nunca salió.

La conciliación resuelve esa duda **preguntando a la red** hasta obtener una respuesta definitiva. Mientras tanto, la reserva se mantiene intacta. Si el plazo se agota sin respuesta, la decisión pasa a una persona (UC-09).

## Precondiciones

- La transferencia está en `CONFIRMATION_UNKNOWN` (UC-07, flujo 8b).
- La reserva de fondos sigue `ACTIVE`.

## Flujo principal

1. El conciliador toma las transferencias en `CONFIRMATION_UNKNOWN` cuya próxima consulta ha vencido.
2. Consulta la red con `GET /payments/{reference}`, fuera de cualquier transacción.
3. La red responde `ACCEPTED`. La transferencia pasa a `CAPTURING` y continúa como en UC-07, paso 8.

### Flujos alternativos

- **3a. La red responde `REJECTED`:** la transferencia pasa a `RELEASING` y continúa como en UC-07, flujo 8a.
- **3b. La red responde `404`, el pago nunca llegó:** se reenvía con `POST /payments` y la **misma** referencia. Es seguro porque la red es idempotente: si el primer envío apareciera más tarde, la red lo trataría como el mismo pago. El resultado del reenvío se trata como en UC-07, pasos 7 y 8.
- **3c. La red responde `PROCESSING`, no responde o falla:** se programa la siguiente consulta con backoff.
- **3d. Se agota el plazo de conciliación:** la transferencia pasa a `MANUAL_REVIEW` con la reserva intacta y se registra una alerta. Continúa en UC-09.

## Requisitos

| ID | Requisito (EARS) |
|---|---|
| RF-08.1 | Cuando una transferencia pase a `CONFIRMATION_UNKNOWN`, el sistema debe programar su primera consulta 5 s después y fijar el límite de conciliación 15 minutos después. |
| RF-08.2 | Mientras una transferencia esté en `CONFIRMATION_UNKNOWN` y su próxima consulta haya vencido, el conciliador debe reclamarla en una transacción corta y consultar la red fuera de ella. |
| RF-08.3 | Cuando la red responda `ACCEPTED`, el sistema debe pasar a `CAPTURING` y guardar `CaptureFunds` en el outbox en la misma transacción. |
| RF-08.4 | Cuando la red responda `REJECTED`, el sistema debe pasar a `RELEASING`, guardar el motivo y `ReleaseFunds` en el outbox en la misma transacción. |
| RF-08.5 | Cuando la red responda `404`, el sistema debe reenviar el pago con la misma referencia y el mismo contenido, y tratar la respuesta como en RF-07.9 a RF-07.12. Un timeout del reenvío mantiene la transferencia en `CONFIRMATION_UNKNOWN`. |
| RF-08.6 | Si la red responde `PROCESSING`, agota los 2 s de tiempo de respuesta, falla o tiene el circuito abierto, el sistema debe programar la siguiente consulta con backoff exponencial desde 5 s hasta un máximo de 2 minutos, con jitter. |
| RF-08.7 | Cuando se alcance el límite de conciliación sin respuesta definitiva, el sistema debe pasar la transferencia a `MANUAL_REVIEW`, registrar una alerta y contarla en la métrica `transfers.manual_review`. |
| RF-08.8 | El sistema debe guardar en cada transferencia el número de consultas, la fecha de la última y la última respuesta de la red, para que el operador pueda revisarlas en UC-09. |
| RF-08.9 | El sistema nunca debe liberar una reserva en `CONFIRMATION_UNKNOWN` sin una respuesta `REJECTED` de la red o una decisión de un operador. |
| RF-08.10 | Donde se configuren, el retardo inicial, el máximo del backoff y el límite de conciliación deben poder cambiarse por variable de entorno. |

## Parámetros

| Parámetro | Valor por defecto |
|---|---|
| Primera consulta | 5 s después del timeout |
| Backoff | Exponencial con jitter, hasta 2 minutos entre consultas |
| Límite de conciliación | 15 minutos desde el timeout |
| Timeout de respuesta de la consulta | 2 s |

Son valores de demostración: permiten ver el flujo completo en una sesión. En una red real, la conciliación puede durar horas o hasta el siguiente ciclo de compensación entre bancos.

## Criterios de aceptación

```gherkin
Escenario: CA-08.1 Respuesta perdida, pago aceptado
  Dado que alice transfirió 250.00 a una cuenta que termina en 9002
  Y la transferencia está en CONFIRMATION_UNKNOWN
  Cuando el conciliador consulta la red
  Entonces la transferencia termina COMPLETED
  Y la red tiene un único pago con esa referencia
  Y alice tiene balance 750.00

Escenario: CA-08.2 Pago que nunca llegó
  Dado que alice transfirió a una cuenta que termina en 9003
  Y la transferencia está en CONFIRMATION_UNKNOWN
  Cuando el conciliador consulta la red y recibe 404
  Entonces reenvía el pago con la misma referencia
  Y la transferencia termina COMPLETED con un único pago en la red

Escenario: CA-08.3 Conciliación con rechazo
  Dado que una transferencia está en CONFIRMATION_UNKNOWN
  Y la red tiene registrado su pago como REJECTED
  Cuando el conciliador consulta la red
  Entonces la transferencia termina REJECTED
  Y la reserva se libera

Escenario: CA-08.4 Red caída durante la conciliación
  Dado que una transferencia está en CONFIRMATION_UNKNOWN
  Y la red no responde
  Cuando pasan varias consultas
  Entonces la transferencia sigue en CONFIRMATION_UNKNOWN con la reserva ACTIVE
  Y el intervalo entre consultas crece hasta 2 minutos

Escenario: CA-08.5 Plazo agotado
  Dado que alice transfirió a una cuenta que termina en 9004
  Cuando se agota el límite de conciliación
  Entonces la transferencia pasa a MANUAL_REVIEW
  Y la reserva sigue ACTIVE
  Y se registra una alerta y la métrica transfers.manual_review aumenta

Escenario: CA-08.6 Caída de transfer-service durante la conciliación
  Dado que una transferencia está en CONFIRMATION_UNKNOWN
  Y transfer-service se detiene y vuelve a arrancar
  Cuando el conciliador retoma su trabajo
  Entonces la transferencia se concilia sin perder el límite original
```

## Notas técnicas

- El conciliador y el despachador de UC-07 usan el mismo mecanismo de reclamo con `FOR UPDATE SKIP LOCKED`. Con varias instancias de transfer-service, cada transferencia la consulta una sola a la vez.
- La próxima consulta y el límite se guardan en la tabla `transfer`, no en memoria. Por eso una caída no reinicia el plazo (CA-08.6).
- Las pruebas usan un límite de segundos en lugar de minutos, configurado por variable de entorno.
- **Última respuesta guardada (RF-08.8):** `ACCEPTED`, `REJECTED`, `PROCESSING`, `NO_ANSWER` (timeout o respuesta inesperada) o `NOT_PROCESSED` (`5xx`, conexión rechazada o circuito abierto). Si la consulta devolvió `404` y se reenvió el pago, se guarda la respuesta del reenvío con el prefijo `RESENT_`, por ejemplo `RESENT_NO_ANSWER`.
- **Jitter:** cada intervalo se acorta al azar hasta un 20 %, para que las transferencias que se quedaron sin confirmar a la vez no consulten a la red a la vez. La última consulta nunca se programa después del límite, así que el paso a `MANUAL_REVIEW` llega a tiempo.
- **Qué pasaría si se quitara:** cada timeout terminaría en una decisión a ciegas. Liberar arriesga pagar dos veces y capturar, cobrar algo que no salió. El invariante 4 ("toda transferencia llega a un estado final o queda señalada para revisión manual") depende de este caso de uso.

## Tareas de implementación

- [x] Columnas de conciliación en `transfer`: próxima consulta, límite, número de consultas y última respuesta.
- [x] Conciliador programado con reclamo por `SKIP LOCKED` y backoff con jitter.
- [x] Cliente de consulta a la red con timeout de 2 s y el circuit breaker compartido con el envío.
- [x] Métrica `transfers.manual_review` y alerta al agotar el plazo.
- [x] Pruebas de integración con un stub de la red para CA-08.1 a CA-08.6 y RF-08.5.
- [x] Pruebas de punta a punta con el simulador para CA-08.1, CA-08.2 y CA-08.5.
