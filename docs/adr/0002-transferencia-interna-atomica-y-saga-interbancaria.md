# ADR 0002: Transferencia interna atómica y saga solo para la interbancaria

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

Una transferencia mueve dinero de una cuenta a otra. Es tentador repartir el débito y el crédito entre servicios distintos y coordinarlos con una saga, porque así se "demuestran" microservicios. Pero una saga cambia una garantía fuerte (atomicidad) por una débil (consistencia eventual con compensaciones), y eso solo se justifica cuando no hay alternativa.

## Decisión

- `account-service` es la única autoridad sobre cuentas, saldos y libro mayor. Todas las cuentas de NoviceBank viven en su base de datos.
- Una **transferencia interna** se registra como un único asiento contable de partida doble, en una transacción ACID.
- Una **transferencia interbancaria** usa una saga orquestada por `transfer-service`: reserva de fondos, envío a la red externa, y luego captura o liberación de la reserva. La red externa no puede participar en nuestra transacción, así que aquí la saga es inevitable.
- Ante un timeout de la red externa, la transferencia pasa a `CONFIRMATION_UNKNOWN` y se concilia. Nunca se compensa sin una respuesta explícita de rechazo.

## Alternativas consideradas

- **Servicio de débito y servicio de crédito separados, con saga:** se descartó porque introduce estados intermedios visibles (dinero que salió y aún no llegó) y compensaciones, sin ningún beneficio para el dominio.
- **Two-phase commit (XA) entre servicios:** se descartó porque bloquea recursos entre servicios, depende de un coordinador y no está disponible con Kafka ni con APIs HTTP de terceros.

## Consecuencias

- El invariante "el dinero no se crea ni se destruye" se garantiza con transacciones locales en el caso más frecuente.
- La saga, la compensación y la conciliación se concentran donde tienen sentido real.
- `account-service` puede convertirse en cuello de botella. Se mitiga con varias instancias, bloqueos por fila y cuentas de sistema sin saldo materializado.
