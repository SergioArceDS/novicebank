# ADR 0024: Número de cuenta externo en una instrucción de pago temporal

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

El [ADR 0015](0015-exposicion-minima-del-numero-de-cuenta.md) establece que transfer-service no guarda el número de cuenta destino completo: la tabla `transfer` solo tiene el enmascarado, y el completo vive en el mensaje del outbox, que se borra 24 horas después de publicarse. En la transferencia interna basta, porque el número solo se necesita para construir `PostInternalTransfer` en la misma transacción que crea la transferencia.

En la transferencia interbancaria no basta. El número se necesita después del `POST`:

- El despachador de pagos llama a la red cuando la transferencia llega a `FUNDS_RESERVED`, después de que account-service confirme la reserva.
- La conciliación (UC-08) reenvía el pago con el mismo contenido si la red responde `404`, hasta 15 minutos después del timeout.

## Decisión

- El número externo completo se guarda en una tabla aparte, `payment_instruction`, una fila por transferencia, en la misma transacción que crea la transferencia `INTERBANK`. El código del banco destino no es un dato sensible y la API lo devuelve, así que se guarda en `transfer`, junto al número enmascarado.
- Solo la leen el despachador y el conciliador para construir la petición a la red. Ninguna respuesta de la API la expone, y el número nunca aparece en logs ni en atributos de traza.
- **La fila se borra en cuanto la red da una respuesta definitiva** (`ACCEPTED` o `REJECTED`), en la misma transacción que pasa la transferencia a `CAPTURING` o `RELEASING`. A partir de ahí no hay más envíos. Una resolución manual (UC-09) tampoco reenvía, así que también la borra. Y si account-service rechaza la reserva, la transferencia termina sin llegar a la red y la fila se borra en la misma transacción que la pasa a `REJECTED`.
- La tabla `transfer` sigue guardando solo el número enmascarado. Las columnas del destino enmascarado se amplían para admitir números externos de 6 a 20 dígitos, enmascarados igual: asteriscos y los 4 últimos dígitos.
- account-service no recibe el número externo completo: `CaptureFunds` lleva solo el enmascarado y el código de banco, que es lo que necesita el extracto.
- La fila guarda también el contexto de traza (`traceparent`) de la petición que creó la transferencia. El despachador y el conciliador lo retoman al llamar a la red, para que toda la saga, desde el `POST` hasta el evento final, sea una sola traza (requisito no funcional de UC-07). Sin él, cada llamada a la red empezaba una traza nueva y la saga quedaba partida en dos. Se añadió en la migración V4.

Este ADR precisa el 0015 para la transferencia interbancaria, sin reemplazarlo.

## Alternativas consideradas

- **Guardar el número completo en `transfer`:** contradice el ADR 0015 y lo conservaría durante toda la vida de la transferencia, cuando solo hace falta unos minutos.
- **Cifrar la columna en la aplicación:** obliga a gestionar claves y rotación sin reducir la exposición real en local. El cifrado en reposo llegará con la base de datos gestionada de la fase 6.
- **Que account-service devuelva el número en `FundsReserved`:** lo repartiría por Kafka y por un servicio que no lo necesita, y la conciliación seguiría sin tenerlo para reenviar.
- **Leerlo del mensaje del outbox:** el outbox es un mecanismo de publicación, con su propia purga, y no un almacén que otros procesos deban consultar.

## Consecuencias

- El número completo vive en transfer-service solo mientras el pago está en curso: normalmente segundos, como mucho el plazo de conciliación.
- Una transferencia en `MANUAL_REVIEW` conserva la fila hasta que un operador la resuelve, porque la red podría seguir sin conocer el pago.
- El reenvío de la conciliación tiene el mismo contenido que el envío original, como exige la idempotencia de la red (RF-08.5).
