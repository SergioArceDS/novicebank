# UC-04: Consultar el extracto

| | |
|---|---|
| **Actor** | Cliente |
| **Fase** | 1 (los movimientos de transferencia aparecen en la fase 2) |
| **Servicio** | account-service |
| **Endpoint** | `GET /api/v1/accounts/{accountId}/entries` |

## Objetivo

El cliente revisa los movimientos de una cuenta, del más reciente al más antiguo, y entiende de dónde sale su saldo.

## Requisitos

| ID | Requisito (EARS) |
|---|---|
| RF-04.1 | Cuando un cliente consulte el extracto de una cuenta propia, el sistema debe devolver sus movimientos ordenados del más reciente al más antiguo. |
| RF-04.2 | El sistema debe asignar a cada movimiento un número de secuencia por cuenta, consecutivo y sin huecos, y usarlo para ordenar y paginar. |
| RF-04.3 | Cada movimiento debe incluir tipo, sentido (`CREDIT` o `DEBIT`), importe, moneda, saldo resultante, concepto, fecha y, si existe, el número enmascarado de la contraparte, su código de banco (`counterpartyBankCode`, solo en las interbancarias, desde la fase 4) y el identificador de la transferencia. |
| RF-04.4 | El sistema debe paginar por cursor según las convenciones de la API. |
| RF-04.5 | Donde se indiquen `from` y `to`, el sistema debe devolver solo los movimientos registrados en ese intervalo, con ambos extremos incluidos. |
| RF-04.6 | Si `from` es posterior a `to`, el sistema debe responder `VALIDATION_FAILED`. |
| RF-04.7 | Si la cuenta no existe o pertenece a otro cliente, el sistema debe responder `404` con `ACCOUNT_NOT_FOUND`. |
| RF-04.8 | El saldo resultante del movimiento más reciente debe coincidir siempre con el saldo contable de la cuenta. |

### Tipos de movimiento

| Tipo | Sentido | Fase |
|---|---|---|
| `DEMO_DEPOSIT` | `CREDIT` | 1 |
| `TRANSFER_OUT` | `DEBIT` | 2 |
| `TRANSFER_IN` | `CREDIT` | 2 |
| `INTERBANK_TRANSFER_OUT` | `DEBIT` | 4 |

Las reservas de fondos de la fase 4 no son movimientos: afectan al saldo disponible, no al contable, y no aparecen en el extracto.

## API

```http
GET /api/v1/accounts/0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f/entries?limit=2
Authorization: Bearer <token>
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{
  "items": [
    {
      "id": "c4b3a291-0f8e-4d7c-9b6a-5e4d3c2b1a09",
      "sequence": 3,
      "type": "TRANSFER_OUT",
      "direction": "DEBIT",
      "amount": "150.00",
      "currency": "USD",
      "balanceAfter": "850.00",
      "description": "Dinner",
      "counterpartyAccountNumber": "********8559",
      "transferId": "7e6d5c4b-3a29-4180-9f7e-6d5c4b3a2910",
      "postedAt": "2026-12-14T16:02:11Z"
    },
    {
      "id": "b3a29180-f7e6-4d5c-8b3a-291807f6e5d4",
      "sequence": 2,
      "type": "DEMO_DEPOSIT",
      "direction": "CREDIT",
      "amount": "500.00",
      "currency": "USD",
      "balanceAfter": "1000.00",
      "description": "Demo deposit",
      "postedAt": "2026-12-14T15:45:00Z"
    }
  ],
  "nextCursor": "eyJzIjoyfQ"
}
```

### Parámetros

| Parámetro | Obligatorio | Descripción |
|---|---|---|
| `limit` | No | Entre 1 y 100. Por defecto, 20 |
| `cursor` | No | El `nextCursor` de la página anterior |
| `from`, `to` | No | Instantes ISO 8601 en UTC |

## Errores

| HTTP | `code` | Causa |
|---|---|---|
| 400 | `VALIDATION_FAILED` | `limit` fuera de rango, cursor ilegible, fechas mal formadas o `from` posterior a `to` |
| 404 | `ACCOUNT_NOT_FOUND` | La cuenta no existe o es de otro cliente |

## Criterios de aceptación

```gherkin
Escenario: CA-04.1 Orden y saldo resultante
  Dado que la cuenta de alice recibió depósitos de 100.00, 200.00 y 300.00, en ese orden
  Cuando consulta el extracto
  Entonces recibe 3 movimientos con secuencias 3, 2 y 1
  Y sus saldos resultantes son 600.00, 300.00 y 100.00

Escenario: CA-04.2 Paginación completa sin duplicados
  Dado que la cuenta de alice tiene 45 movimientos
  Cuando recorre el extracto con limit 20 siguiendo nextCursor
  Entonces recibe 3 páginas de 20, 20 y 5 movimientos
  Y la última página no tiene nextCursor
  Y no hay movimientos repetidos ni faltantes

Escenario: CA-04.3 Movimientos nuevos durante la paginación
  Dado que alice obtuvo la primera página de su extracto
  Y después se registra un movimiento nuevo
  Cuando pide la segunda página con el cursor recibido
  Entonces no aparece ningún movimiento repetido

Escenario: CA-04.4 Filtro por fechas
  Dado que la cuenta de alice tiene movimientos de varios días
  Cuando consulta el extracto con from y to de un solo día
  Entonces solo recibe los movimientos de ese día

Escenario: CA-04.5 Cuenta ajena
  Cuando alice consulta el extracto de una cuenta de bob
  Entonces recibe 404 con code ACCOUNT_NOT_FOUND

Escenario: CA-04.6 Cursor manipulado
  Cuando alice envía un cursor que no es válido
  Entonces recibe 400 con code VALIDATION_FAILED
```

## Notas técnicas

- La secuencia se asigna con la fila de la cuenta ya bloqueada (`última secuencia + 1`), así que es consecutiva sin necesidad de otro mecanismo.
- Índice único `(account_id, sequence)`. La consulta es `WHERE account_id = ? AND sequence < ? ORDER BY sequence DESC LIMIT ?`: el coste es el mismo para la primera página que para la página mil.
- Solo los movimientos de cuentas de cliente llevan secuencia y saldo resultante. Las cuentas de sistema no se bloquean (ver UC-02), así que no pueden asignar una secuencia consecutiva. Tampoco tienen extracto público: su auditoría se hace sumando asientos.
- El número de la contraparte se guarda en el movimiento al registrarlo. Así el extracto no depende de otras tablas ni de otros servicios.

## Tareas de implementación

- [x] Columnas `sequence` y `balance_after` en `ledger_entry`, con su índice único.
- [x] Codificación y decodificación del cursor, rechazando valores manipulados.
- [x] Consulta paginada con proyección de solo lectura.
- [x] Pruebas de integración para CA-04.1 a CA-04.6.
