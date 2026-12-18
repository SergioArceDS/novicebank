# UC-06: Consultar transferencias

| | |
|---|---|
| **Actor** | Cliente |
| **Fase** | 2 |
| **Servicio** | transfer-service |
| **Endpoints** | `GET /api/v1/transfers/{transferId}` y `GET /api/v1/transfers` |

## Objetivo

Como la transferencia es asíncrona, el cliente necesita consultar su estado hasta que termine y revisar su historial de órdenes.

Quien recibe una transferencia no la ve aquí, sino como movimiento `TRANSFER_IN` en su extracto (UC-04). Este caso de uso muestra las órdenes que el cliente ha enviado.

## Requisitos

| ID | Requisito (EARS) |
|---|---|
| RF-06.1 | Cuando un cliente consulte una transferencia que él inició, el sistema debe devolver su estado actual y todos sus datos. |
| RF-06.2 | Si la transferencia no existe o la inició otro cliente, el sistema debe responder `404` con `TRANSFER_NOT_FOUND`. |
| RF-06.3 | Cuando la transferencia esté en `REJECTED`, el sistema debe incluir el motivo en `rejectionReason`. |
| RF-06.4 | Cuando la transferencia esté en un estado final, el sistema debe incluir la fecha de finalización en `completedAt`. |
| RF-06.5 | Cuando un cliente consulte su historial, el sistema debe devolver solo las transferencias que él inició, de la más reciente a la más antigua, paginadas por cursor. |
| RF-06.6 | Donde se indique `status`, el sistema debe devolver solo las transferencias en ese estado. |
| RF-06.7 | Si `status` no es un estado válido, el sistema debe responder `VALIDATION_FAILED`. |
| RF-06.8 | El sistema debe devolver el número de la cuenta destino enmascarado, como en la respuesta de creación (RF-05.19). |

## API

```http
GET /api/v1/transfers/7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910
Authorization: Bearer <token>
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{
  "id": "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910",
  "type": "INTERNAL",
  "status": "REJECTED",
  "sourceAccountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "destinationAccountNumber": "********8559",
  "amount": "150.00",
  "currency": "USD",
  "description": "Dinner",
  "rejectionReason": "INSUFFICIENT_FUNDS",
  "createdAt": "2026-12-14T16:02:10Z",
  "completedAt": "2026-12-14T16:02:11Z"
}
```

```http
GET /api/v1/transfers?status=COMPLETED&limit=20
Authorization: Bearer <token>
```

Responde `{ "items": [...], "nextCursor": "..." }` según las convenciones de paginación.

### Consulta del estado mientras está pendiente

Mientras la transferencia esté `PENDING`, la respuesta incluye `Retry-After: 1`, para indicar al cliente cuándo volver a consultar. Los avisos por correo de la fase 5 (UC-10) complementan esta consulta.

## Errores

| HTTP | `code` | Causa |
|---|---|---|
| 400 | `VALIDATION_FAILED` | `transferId` no es un UUID, `status` inválido, `limit` fuera de rango o cursor ilegible |
| 404 | `TRANSFER_NOT_FOUND` | La transferencia no existe o la inició otro cliente |

## Criterios de aceptación

```gherkin
Escenario: CA-06.1 Consulta de una transferencia completada
  Dado que alice inició una transferencia que terminó COMPLETED
  Cuando la consulta
  Entonces recibe 200 con status COMPLETED y completedAt
  Y destinationAccountNumber muestra solo los 4 últimos dígitos

Escenario: CA-06.2 Consulta de una transferencia rechazada
  Dado que alice inició una transferencia que terminó REJECTED por INSUFFICIENT_FUNDS
  Cuando la consulta
  Entonces recibe 200 con status REJECTED y rejectionReason INSUFFICIENT_FUNDS

Escenario: CA-06.3 Transferencia pendiente
  Dado que alice inició una transferencia que sigue PENDING
  Cuando la consulta
  Entonces recibe 200 con status PENDING y la cabecera Retry-After

Escenario: CA-06.4 Transferencia de otro cliente
  Dado que bob inició una transferencia
  Cuando alice la consulta
  Entonces recibe 404 con code TRANSFER_NOT_FOUND

Escenario: CA-06.5 Historial filtrado
  Dado que alice tiene 3 transferencias COMPLETED y 2 REJECTED
  Cuando consulta su historial con status REJECTED
  Entonces recibe exactamente las 2 rechazadas, de la más reciente a la más antigua

Escenario: CA-06.6 El destinatario no ve la orden
  Dado que alice transfirió a bob
  Cuando bob consulta su historial de transferencias
  Entonces esa transferencia no aparece
  Y sí aparece como TRANSFER_IN en el extracto de su cuenta
```

## Notas técnicas

- La paginación usa `(created_at, id)` como clave de orden, con un índice `(initiator_id, created_at DESC, id DESC)`.
- El filtro por propietario se aplica en la consulta a la base de datos.

## Tareas de implementación

- [x] Consultas de solo lectura para el detalle y el historial, con el filtro por propietario en SQL y paginación por `(created_at, id)`.
- [x] Cabecera `Retry-After` en las transferencias pendientes.
- [x] Pruebas de integración para CA-06.1 a CA-06.6. La parte de CA-06.6 sobre el extracto de bob (`TRANSFER_IN`) se cubre en account-service y en la prueba de punta a punta de la fase.
