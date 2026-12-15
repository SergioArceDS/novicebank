# UC-03: Consultar cuentas y saldo

| | |
|---|---|
| **Actor** | Cliente |
| **Fase** | 1 |
| **Servicio** | account-service |
| **Endpoints** | `GET /api/v1/accounts` y `GET /api/v1/accounts/{accountId}` |

## Objetivo

El cliente ve sus cuentas y cuánto dinero tiene en cada una.

## Conceptos

- **Saldo contable (`balance`):** todo el dinero registrado en la cuenta.
- **Saldo disponible (`availableBalance`):** lo que se puede gastar, es decir, el saldo contable menos las reservas activas. Las reservas aparecen en la fase 4 con las transferencias interbancarias. Hasta entonces, ambos saldos coinciden.

## Requisitos

| ID | Requisito (EARS) |
|---|---|
| RF-03.1 | Cuando un cliente consulte sus cuentas, el sistema debe devolver todas las que le pertenecen, ordenadas por fecha de apertura ascendente, y ninguna otra. |
| RF-03.2 | Cuando un cliente consulte una cuenta propia, el sistema debe devolver su número, moneda, estado, saldo contable, saldo disponible y fecha de apertura. |
| RF-03.3 | Si la cuenta no existe o pertenece a otro cliente, el sistema debe responder `404` con `ACCOUNT_NOT_FOUND`. |
| RF-03.4 | El sistema debe devolver ambos saldos leídos del mismo estado de la cuenta, para que nunca se muestre una combinación que no existió. |
| RF-03.5 | El sistema nunca debe devolver las cuentas de sistema (`FUNDING`, `CLEARING`) a un cliente. |

## API

```http
GET /api/v1/accounts
Authorization: Bearer <token>
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{
  "items": [
    {
      "id": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
      "number": "482019375518",
      "currency": "USD",
      "status": "ACTIVE",
      "balance": "500.00",
      "availableBalance": "500.00",
      "openedAt": "2026-12-14T15:30:00Z"
    }
  ]
}
```

La lista no se pagina porque un cliente tiene como máximo 5 cuentas. Se envuelve en `items` para poder añadir campos sin romper el contrato.

`GET /api/v1/accounts/{accountId}` devuelve un único objeto con los mismos campos.

## Errores

| HTTP | `code` | Causa |
|---|---|---|
| 400 | `VALIDATION_FAILED` | `accountId` no es un UUID |
| 404 | `ACCOUNT_NOT_FOUND` | La cuenta no existe o es de otro cliente |

## Criterios de aceptación

```gherkin
Escenario: CA-03.1 Listado de cuentas propias
  Dado que alice tiene 2 cuentas y bob tiene 1
  Cuando alice consulta sus cuentas
  Entonces recibe 200 con exactamente sus 2 cuentas, ordenadas por fecha de apertura

Escenario: CA-03.2 Cliente sin cuentas
  Dado que bob no tiene cuentas
  Cuando consulta sus cuentas
  Entonces recibe 200 con items vacío

Escenario: CA-03.3 Detalle de una cuenta propia
  Dado que alice tiene una cuenta con saldo 500.00
  Cuando consulta esa cuenta
  Entonces recibe 200 con balance 500.00 y availableBalance 500.00

Escenario: CA-03.4 Cuenta ajena
  Dado que bob tiene una cuenta
  Cuando alice consulta la cuenta de bob
  Entonces recibe 404 con code ACCOUNT_NOT_FOUND

Escenario: CA-03.5 Identificador inválido
  Cuando alice consulta la cuenta "abc"
  Entonces recibe 400 con code VALIDATION_FAILED
```

## Tareas de implementación

- [ ] Puerto de consulta `GetAccountsQuery` con proyecciones de solo lectura (`@Transactional(readOnly = true)`).
- [ ] Filtro por propietario en la consulta a la base de datos, no en memoria.
- [ ] Pruebas de integración para CA-03.1 a CA-03.5.
