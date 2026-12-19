# ADR 0023: Simulador de la red interbancaria en memoria y con API de control para las pruebas

- **Estado:** Aceptado
- **Fecha:** 2026-12-18

## Contexto

La transferencia interbancaria (UC-07 a UC-09) depende de una red externa que es lenta, falla y a veces pierde respuestas. Para demostrar la saga, la compensación y la conciliación hace falta un tercero que se comporte así a voluntad, y de forma determinista en las pruebas.

Ese tercero tiene que recordar los pagos: la idempotencia por referencia y la conciliación (`GET /payments/{reference}`) dependen de que la red sepa qué recibió. Además, varias pruebas necesitan cambiar su comportamiento en mitad del escenario: que la red caiga y vuelva (CA-07.6) o que un pago pendiente se resuelva más tarde (CA-09.5). También tienen que comprobar cuántas veces llegó un pago.

## Decisión

- **Módulo propio, `clearing-network-simulator`**, en el puerto 8090, con estructura por capas ([ADR 0008](0008-hexagonal-selectiva-con-archunit.md)). No se registra en Eureka porque representa a un tercero, y no pasa por el gateway.
- **Pagos en memoria**, en un `ConcurrentHashMap` por referencia. El primer envío de una referencia se guarda con `putIfAbsent`, así que dos envíos simultáneos producen un solo pago.
- **Comportamiento determinista por los 4 últimos dígitos** del número de cuenta destino (`9001` a `9005`), según la tabla de UC-07.
- **Fallos aleatorios configurables** para el resto de cuentas: indisponibilidad, respuestas perdidas y demoras, cada uno con su porcentaje por variable de entorno. Por defecto valen cero.
- **Una respuesta perdida es una respuesta lenta.** El simulador procesa el pago y responde cuando ya pasó el retardo configurado (5 s), que supera el timeout de 3 s de transfer-service. Desde el cliente, es indistinguible de una respuesta que se perdió por el camino.
- **`POST /payments` puede responder `202` con `PROCESSING`** cuando la red acepta la petición pero todavía no tiene resultado. transfer-service lo trata igual que un timeout: el resultado es desconocido.
- **API de control bajo `/admin`, solo para pruebas y demostraciones:**
  - `GET` y `PUT /admin/outage` activan o desactivan una caída total de la red. Durante la caída, todas las llamadas responden `503`.
  - `GET /admin/payments/{reference}` informa cuántas veces llegó una referencia y su estado.
  - `PUT /admin/payments/{reference}/settlement` resuelve como `ACCEPTED` o `REJECTED` un pago en `PROCESSING`.

## Alternativas consideradas

- **WireMock en modo servidor:** sirve para las pruebas de integración de transfer-service, donde se usa. Como simulador no basta: modelar con stubs la idempotencia, los estados y el "primer envío sí, el segundo no" exige extensiones que acaban siendo un servicio propio más difícil de leer.
- **Guardar los pagos en PostgreSQL:** sobreviviría a un reinicio, pero añade base de datos, Flyway y un contenedor más para algo que no es parte de NoviceBank.
- **Simular la caída deteniendo el proceso:** al reiniciarse se perderían los pagos en memoria, justo lo que las pruebas de conciliación necesitan consultar.
- **Toxiproxy u otro proxy de fallos de red:** simula cortes y latencia, pero no respuestas de negocio como un rechazo o un pago pendiente. Es otra pieza de infraestructura que se puede valorar en las pruebas de carga de la fase 5.

## Consecuencias

- Si el simulador se reinicia, olvida los pagos. Una conciliación recibiría `404` y reenviaría con la misma referencia, que el simulador procesaría como nueva. Ninguna prueba reinicia el simulador, y una red real nunca olvida un pago: es una limitación aceptada del doble de pruebas, no del diseño.
- La API `/admin` no tiene autenticación. Por eso el simulador escucha solo en `127.0.0.1` (`SERVER_ADDRESS`, que se abrirá cuando corra en un contenedor) y nunca está detrás del gateway. Una red real no ofrecería nada parecido.
- Los pagos se acumulan en memoria mientras el proceso vive. Para las pruebas de punta a punta y de carga (miles de pagos) es despreciable.
- El simulador registra los números de cuenta enmascarados, igual que los servicios de NoviceBank ([ADR 0015](0015-exposicion-minima-del-numero-de-cuenta.md)), para que el escaneo de logs no tenga excepciones.
