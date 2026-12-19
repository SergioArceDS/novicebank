# ADR 0025: Resolución manual auditada en una tabla y contrastada con la red

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

La resolución de una transferencia en `MANUAL_REVIEW` (UC-09) es la única operación en la que una persona decide sobre el dinero de un cliente. UC-09 pide registrar cada intento, aceptado o rechazado, como evento de auditoría (RF-09.9), y consultar la red antes de aplicar la decisión (RF-09.5).

Hasta ahora la auditoría de NoviceBank era el libro mayor y `idempotency_record`. El [ADR 0014](0014-politica-de-logs-y-trazas.md) descarta los logs como auditoría porque no garantizan durabilidad ni integridad. Ninguno de los dos registros sirve aquí: el libro mayor no sabe quién decidió, e `idempotency_record` se purga a las 24 horas y no guarda los intentos rechazados.

## Decisión

- **La decisión aplicada vive en la transferencia.** La tabla `transfer` gana cuatro columnas: `resolved_by` (el `sub` del operador), `resolution_decision`, `resolution_note` y `resolved_at`. Forman parte del agregado `Transfer` como el valor `OperatorResolution`, y un `CHECK` impide combinaciones incoherentes: o están las cuatro vacías, o hay operador, nota y fecha, y la decisión encaja con el estado (`CONFIRM` con `CAPTURING`/`COMPLETED`, `DISCARD` con `RELEASING`/`REJECTED`).
- **Cada intento queda en `manual_review_audit_event`**, una tabla de solo inserción con el operador, la transferencia, la decisión, la respuesta de la red y el resultado: `APPLIED`, `CONFLICTS_WITH_NETWORK`, `NOT_IN_MANUAL_REVIEW` o `TRANSFER_NOT_FOUND`. No tiene clave foránea a `transfer`, para poder registrar también los intentos sobre transferencias que no existen. No se purga.
- **El evento de un intento aceptado se guarda en la misma transacción** que la decisión, el cambio de estado, el borrado de `payment_instruction` y la orden del outbox. Los de un intento rechazado se guardan en una transacción propia, porque la transferencia no cambia.
- **La nota solo se guarda en la transferencia.** No va al evento de auditoría ni a los logs, porque puede contener datos personales. El log de cada intento lleva el `sub` del operador, la transferencia, la decisión, la respuesta de la red y el resultado.
- **La consulta a la red se hace fuera de la transacción**, con el timeout de consulta ya configurado (2 s). Así ninguna fila queda bloqueada mientras se espera a la red. Antes de consultar se comprueba que la transferencia existe y está en `MANUAL_REVIEW`. Al aplicar se vuelve a comprobar con la fila bloqueada, para que dos operadores no resuelvan la misma transferencia a la vez: el segundo recibe `409 TRANSFER_NOT_IN_MANUAL_REVIEW`.
- **Solo contradice la decisión una respuesta definitiva contraria:** `ACCEPTED` ante un `DISCARD` o `REJECTED` ante un `CONFIRM`. Cualquier otra respuesta, incluido `404` (la red no conoce el pago), un timeout o el circuito abierto, deja aplicar la decisión, porque es justo la falta de información para la que existe la revisión manual (flujo 4c). A diferencia de la conciliación, la resolución nunca reenvía el pago.
- **La clave de idempotencia tiene ámbito por operador** (RF-09.10). El dueño de una clave pasa a ser el `sub` de quien llama, sea cliente u operador, en lugar de un `CustomerId`.

## Alternativas consideradas

- **Auditar con logs:** el ADR 0014 lo descarta. Un log se puede perder o rotar, y no permite consultar quién resolvió qué.
- **Una tabla de resolución aparte, una fila por transferencia:** separa del agregado una decisión que cambia su estado, y obliga a mantener la coherencia entre dos tablas. Las columnas en `transfer` permiten expresarla con un `CHECK`.
- **Guardar la nota también en el evento de auditoría:** la duplicaría y la conservaría para los intentos rechazados, que no la necesitan.
- **Consultar la red dentro de la transacción:** mantendría la fila bloqueada hasta 2 s por cada intento.
- **Tratar el `404` de la red como contradicción de un `CONFIRM`:** dejaría sin salida una transferencia cuyo pago la red ha perdido, que es uno de los casos que el operador viene a resolver.

## Consecuencias

- Quién resolvió una transferencia, cuándo y por qué se consulta en la propia transferencia. Los intentos rechazados se consultan en `manual_review_audit_event`.
- El cliente sigue sin ver ni la nota ni al operador (RF-09.11): la consulta de transferencias no lee esas columnas.
- La tabla de auditoría crece sin límite, al ritmo de las resoluciones manuales, que deberían ser raras.
- Si un operador confirma un pago que la red no conoce, los fondos se capturan sin que la red lo haya recibido. Es una decisión consciente del operador, que ha verificado el caso por otros medios, y queda auditada.
