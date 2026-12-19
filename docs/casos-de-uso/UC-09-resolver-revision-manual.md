# UC-09: Resolver una transferencia en revisión manual

| | |
|---|---|
| **Actor** | Operador |
| **Fase** | 4 |
| **Servicios** | transfer-service y clearing-network-simulator |
| **Endpoints** | `GET /api/v1/manual-reviews` y `POST /api/v1/manual-reviews/{transferId}/resolution` en transfer-service |
| **Mensajes** | `CaptureFunds` y `ReleaseFunds` |

## Objetivo

Cuando la conciliación agota su plazo (UC-08), el sistema no tiene información suficiente para decidir y no debe adivinar. Un operador averigua qué pasó por otros medios, como una consulta al otro banco, y decide: **confirmar** el pago, lo que captura los fondos, o **descartarlo**, lo que los libera.

Es la única operación en la que una persona decide sobre el dinero de un cliente. Por eso queda auditada y el sistema la contrasta con la red antes de aplicarla.

## Precondiciones

- El operador tiene sesión iniciada con el rol `OPERATOR`.
- La transferencia está en `MANUAL_REVIEW` con la reserva `ACTIVE`.

## Flujo principal

1. El operador consulta la lista de transferencias en revisión manual.
2. Revisa los datos de una: importe, banco destino, número enmascarado, desde cuándo espera y el historial de consultas a la red.
3. Envía su decisión, `CONFIRM` o `DISCARD`, con una nota obligatoria y una `Idempotency-Key`.
4. transfer-service consulta la red una última vez. La respuesta no contradice la decisión.
5. En una sola transacción, guarda la decisión con el operador, la nota y la fecha, pasa la transferencia a `CAPTURING` o `RELEASING` y guarda `CaptureFunds` o `ReleaseFunds` en el outbox.
6. Responde `202 Accepted`. La transferencia termina `COMPLETED` o `REJECTED` como en UC-07.

### Flujos alternativos

- **4a. La red ya tiene una respuesta definitiva que contradice la decisión:** por ejemplo, el operador descarta y la red responde `ACCEPTED`. El sistema responde `409` con `RESOLUTION_CONFLICTS_WITH_NETWORK` y el estado que informa la red, sin aplicar nada. El operador debe revisar el caso de nuevo.
- **4b. La red confirma la decisión:** se aplica como en el flujo principal.
- **4c. La red no responde:** se aplica la decisión del operador. Es justo el caso para el que existe la revisión manual.

## Requisitos

| ID | Requisito (EARS) |
|---|---|
| RF-09.1 | Cuando un operador consulte la lista de revisión manual, el sistema debe devolver las transferencias en `MANUAL_REVIEW` de todos los clientes, de la más antigua a la más reciente, paginadas por cursor. |
| RF-09.2 | El sistema debe incluir en cada elemento el importe, la moneda, el banco destino, el número de cuenta destino enmascarado, la fecha de entrada en revisión, el número de consultas a la red y la última respuesta obtenida. Nunca debe incluir el número completo ni datos del cliente que no necesite el operador. |
| RF-09.3 | Si quien llama no tiene el rol `OPERATOR`, el sistema debe responder `403`. |
| RF-09.4 | Cuando un operador envíe una resolución, el sistema debe exigir `decision` (`CONFIRM` o `DISCARD`), una nota de entre 10 y 500 caracteres y una `Idempotency-Key`. |
| RF-09.5 | Antes de aplicar una resolución, el sistema debe consultar la red con un timeout de 2 s. Si la red informa `ACCEPTED` ante un `DISCARD`, o `REJECTED` ante un `CONFIRM`, debe responder `409` `RESOLUTION_CONFLICTS_WITH_NETWORK` sin modificar nada. |
| RF-09.6 | Cuando la resolución se acepte, el sistema debe guardar en una sola transacción el `sub` del operador, la decisión, la nota, la fecha, el nuevo estado (`CAPTURING` o `RELEASING`) y la orden correspondiente en el outbox, y responder `202`. |
| RF-09.7 | Cuando una transferencia descartada termine, el sistema debe guardar `DISCARDED_BY_OPERATOR` como motivo de rechazo. |
| RF-09.8 | Si la transferencia no existe, el sistema debe responder `404` `TRANSFER_NOT_FOUND`. Si existe pero no está en `MANUAL_REVIEW`, debe responder `409` `TRANSFER_NOT_IN_MANUAL_REVIEW`. |
| RF-09.9 | El sistema debe registrar cada resolución, aceptada o rechazada, como evento de auditoría con el operador, la transferencia, la decisión, la respuesta de la red y el resultado. La nota no se registra en los logs, porque puede contener datos personales. |
| RF-09.10 | El sistema debe aplicar las reglas de `Idempotency-Key` de las convenciones de la API, con ámbito por operador. |
| RF-09.11 | Cuando un cliente consulte una transferencia resuelta (UC-06), el sistema no debe mostrarle la nota ni la identidad del operador. |

## API

### Lista de revisión manual

```http
GET /api/v1/manual-reviews?limit=20
Authorization: Bearer <token de operador>
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{
  "items": [
    {
      "transferId": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
      "amount": "250.00",
      "currency": "USD",
      "destinationBankCode": "ACMEBK01",
      "destinationAccountNumber": "****9004",
      "createdAt": "2026-12-20T10:15:00Z",
      "manualReviewSince": "2026-12-20T10:30:05Z",
      "reconciliationAttempts": 12,
      "lastNetworkStatus": "PROCESSING"
    }
  ]
}
```

### Resolución

```http
POST /api/v1/manual-reviews/1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b/resolution
Authorization: Bearer <token de operador>
Idempotency-Key: 6c5d4e3f-2a1b-4c0d-9e8f-7a6b5c4d3e2f
Content-Type: application/json

{
  "decision": "DISCARD",
  "note": "ACME confirms by phone that the payment was never credited."
}
```

```http
HTTP/1.1 202 Accepted
Location: /api/v1/transfers/1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b
Content-Type: application/json

{
  "transferId": "1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b",
  "decision": "DISCARD",
  "status": "RELEASING",
  "resolvedAt": "2026-12-20T11:02:40Z"
}
```

- **La resolución es un recurso único por transferencia**, de ahí el singular. Un segundo `POST` con otra clave responde `409` `TRANSFER_NOT_IN_MANUAL_REVIEW`.
- El gateway enruta `/api/v1/manual-reviews/**` a transfer-service. Como dice el [ADR 0019](../adr/0019-responsabilidades-del-gateway-en-el-borde.md), el rol lo comprueba el servicio, no el gateway.

## Errores

| HTTP | `code` | Causa |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Falta la decisión, no es válida o la nota no tiene la longitud admitida |
| 403 | `FORBIDDEN` | Quien llama no es operador |
| 404 | `TRANSFER_NOT_FOUND` | La transferencia no existe |
| 409 | `TRANSFER_NOT_IN_MANUAL_REVIEW` | La transferencia no está en revisión manual, por ejemplo porque ya se resolvió |
| 409 | `RESOLUTION_CONFLICTS_WITH_NETWORK` | La red informa un resultado definitivo contrario a la decisión |

Más los comunes: `401`, los de idempotencia y `500`.

## Criterios de aceptación

```gherkin
Escenario: CA-09.1 Lista de revisión manual
  Dado que hay dos transferencias en MANUAL_REVIEW, de alice y de bob
  Cuando oscar consulta la lista de revisión manual
  Entonces recibe ambas, de la más antigua a la más reciente
  Y los números de cuenta aparecen enmascarados

Escenario: CA-09.2 Un cliente no puede resolver
  Cuando alice consulta la lista de revisión manual o envía una resolución
  Entonces recibe 403

Escenario: CA-09.3 Confirmación del operador
  Dado que una transferencia de 250.00 de alice está en MANUAL_REVIEW
  Y la red sigue sin responder
  Cuando oscar la confirma con una nota
  Entonces recibe 202 con status CAPTURING
  Y la transferencia termina COMPLETED
  Y alice tiene balance 750.00

Escenario: CA-09.4 Descarte del operador
  Dado que una transferencia de 250.00 de alice está en MANUAL_REVIEW
  Y la red sigue sin responder
  Cuando oscar la descarta con una nota
  Entonces la transferencia termina REJECTED con motivo DISCARDED_BY_OPERATOR
  Y alice tiene availableBalance 1000.00

Escenario: CA-09.5 Descarte contradicho por la red
  Dado que una transferencia está en MANUAL_REVIEW
  Y la red ya tiene su pago como ACCEPTED
  Cuando oscar la descarta
  Entonces recibe 409 con code RESOLUTION_CONFLICTS_WITH_NETWORK
  Y la transferencia sigue en MANUAL_REVIEW con la reserva ACTIVE

Escenario: CA-09.6 Resolución repetida
  Dado que oscar resolvió una transferencia con la clave K
  Cuando repite la misma petición con la clave K
  Entonces recibe la respuesta original con Idempotent-Replayed: true
  Y cuando envía otra resolución con una clave distinta recibe 409 con code TRANSFER_NOT_IN_MANUAL_REVIEW

Escenario: CA-09.7 Auditoría
  Cuando oscar resuelve una transferencia
  Entonces queda un evento de auditoría con su sub, la decisión y la respuesta de la red
  Y la nota no aparece en los logs
  Y alice, al consultar la transferencia, no ve ni la nota ni al operador
```

## Seguridad

- **Mínimo privilegio:** el rol `OPERATOR` solo da acceso a esta lista y a la resolución. No permite consultar cuentas ni extractos de clientes.
- **Sin datos de más:** el operador ve el número de destino enmascarado. Si necesita el completo para hablar con el otro banco, la referencia (`transferId`) basta para que el otro banco lo identifique.
- **Contraste con la red:** el sistema nunca devuelve el dinero de un pago que la red confirma, aunque lo pida un operador.

## Notas técnicas

- **Dónde queda la decisión:** en la propia transferencia, en las columnas `resolved_by`, `resolution_decision`, `resolution_note` y `resolved_at` (migración V5). Cada intento, aceptado o rechazado, queda además en `manual_review_audit_event`, sin la nota. El diseño está en el [ADR 0025](../adr/0025-auditoria-de-la-resolucion-manual.md).
- **Orden de las comprobaciones:** primero la idempotencia (una repetición con la misma clave devuelve la respuesta original sin consultar la red), después que la transferencia exista y esté en `MANUAL_REVIEW`, después la red y, por último, la transacción que aplica la decisión con la fila bloqueada. Los errores de validación no consultan la red ni dejan evento de auditoría.
- **Qué respuestas de la red contradicen la decisión:** solo `ACCEPTED` ante `DISCARD` y `REJECTED` ante `CONFIRM`. Un `404` (la red no conoce el pago), `PROCESSING`, un timeout o el circuito abierto cuentan como flujo 4c. La resolución nunca reenvía el pago.
- **El `409` de conflicto con la red** lleva la propiedad `networkStatus` con la respuesta de la red, por ejemplo `ACCEPTED`.
- **La lista** se ordena por la fecha de entrada en revisión (`status_changed_at`) y el identificador, con un índice parcial sobre las transferencias en `MANUAL_REVIEW`. El cursor es opaco, como en el resto de listados.
- **Al aplicar la decisión** se borra `payment_instruction` ([ADR 0024](../adr/0024-instruccion-de-pago-interbancario.md)) y la transferencia sigue el mismo camino que una respuesta definitiva de la red: `CaptureFunds` o `ReleaseFunds` en el outbox y estado final al llegar el evento de account-service.
- **Mínimo privilegio:** transfer-service exige `OPERATOR` en `/api/*/manual-reviews/**` y `CUSTOMER` en el resto de `/api/**`, así que un operador tampoco puede consultar transferencias de clientes.

## Tareas de implementación

- [x] Rol `OPERATOR` en la configuración de seguridad de transfer-service y ruta `/api/v1/manual-reviews/**` en el gateway.
- [x] Consulta paginada de la lista de revisión manual.
- [x] Caso de uso de resolución con idempotencia, consulta previa a la red y registro de la decisión.
- [x] Columnas o tabla de resolución: operador, decisión, nota y fecha.
- [x] Evento de auditoría de cada resolución.
- [x] Pruebas de integración para CA-09.1, CA-09.2, CA-09.5 a CA-09.7.
- [x] Pruebas de punta a punta para CA-09.3 y CA-09.4.
