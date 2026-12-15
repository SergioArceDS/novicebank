# UC-02: Recibir un depósito de demostración

| | |
|---|---|
| **Actor** | Cliente |
| **Fase** | 1 |
| **Servicio** | account-service |
| **Endpoint** | `POST /api/v1/accounts/{accountId}/demo-deposits` |

## Objetivo

Sin dinero no hay nada que transferir. Este caso de uso permite fondear una cuenta para probar el sistema. **No es una operación bancaria real**: existe solo porque NoviceBank es una demo, y se puede desactivar por configuración.

Aun así, respeta el libro mayor: el dinero sale de la cuenta de sistema `FUNDING`, de modo que tampoco aquí se crea dinero de la nada y la suma de asientos sigue siendo cero.

## Precondiciones

- El cliente tiene sesión iniciada con el rol `CUSTOMER`.
- La cuenta existe, pertenece al cliente y está `ACTIVE`.
- La funcionalidad está activada (`novicebank.demo.deposits.enabled=true`, el valor por defecto en local).

## Flujo principal

1. El cliente envía el importe, la moneda y una `Idempotency-Key`.
2. El sistema bloquea la cuenta y comprueba la moneda y el límite diario.
3. El sistema registra un asiento contable: débito en `FUNDING` y crédito en la cuenta del cliente.
4. El sistema actualiza el saldo y responde con el resultado.

## Requisitos

| ID | Requisito (EARS) |
|---|---|
| RF-02.1 | Cuando un cliente solicite un depósito válido en una cuenta propia, el sistema debe registrar en una sola transacción un débito en la cuenta `FUNDING` de esa moneda, un crédito de igual importe en la cuenta del cliente y la actualización de su saldo. |
| RF-02.2 | Si el importe no es mayor que cero, supera 1.000,00 o tiene más de dos decimales, el sistema debe rechazarlo con `VALIDATION_FAILED`. |
| RF-02.3 | Si la moneda no coincide con la de la cuenta, el sistema debe rechazarlo con `CURRENCY_MISMATCH`. |
| RF-02.4 | Si la cuenta ya recibió 3 depósitos de demostración en el día UTC actual, el sistema debe rechazarlo con `DEMO_DEPOSIT_LIMIT_REACHED`. |
| RF-02.5 | Si la cuenta no existe o no pertenece al cliente, el sistema debe responder `404` con `ACCOUNT_NOT_FOUND`. |
| RF-02.6 | Si la cuenta no está `ACTIVE`, el sistema debe rechazarlo con `ACCOUNT_NOT_ACTIVE`. |
| RF-02.7 | Donde la funcionalidad esté desactivada, el sistema debe responder `404` con `NOT_FOUND`, como si el endpoint no existiera. |
| RF-02.8 | El sistema debe aplicar las reglas de `Idempotency-Key` de las convenciones de la API. |

## API

```http
POST /api/v1/accounts/0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f/demo-deposits
Authorization: Bearer <token>
Idempotency-Key: 1a0e6c55-2b8d-4c3f-8e6a-7d5b4c3a2f10
Content-Type: application/json

{
  "amount": "500.00",
  "currency": "USD"
}
```

```http
HTTP/1.1 200 OK
Content-Type: application/json

{
  "transactionId": "9b7a6c5d-4e3f-4a2b-8c1d-0e9f8a7b6c5d",
  "accountId": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "amount": "500.00",
  "currency": "USD",
  "balanceAfter": "500.00",
  "postedAt": "2026-12-14T15:31:00Z"
}
```

Responde `200` y no `201` porque el depósito no crea un recurso que se pueda consultar por separado: su resultado aparece en el extracto (UC-04).

## Errores

| HTTP | `code` | Causa |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Importe ausente, no positivo, mayor que 1.000,00 o con más de dos decimales |
| 404 | `ACCOUNT_NOT_FOUND` | La cuenta no existe o es de otro cliente |
| 404 | `NOT_FOUND` | La funcionalidad está desactivada |
| 422 | `CURRENCY_MISMATCH` | La moneda no es la de la cuenta |
| 422 | `ACCOUNT_NOT_ACTIVE` | La cuenta no está activa |
| 422 | `DEMO_DEPOSIT_LIMIT_REACHED` | Ya hubo 3 depósitos hoy en esa cuenta |

## Criterios de aceptación

```gherkin
Escenario: CA-02.1 Depósito correcto
  Dado que alice tiene una cuenta USD con saldo 0.00
  Cuando deposita 500.00 USD
  Entonces recibe 200 con balanceAfter 500.00
  Y su saldo contable y disponible es 500.00
  Y el libro mayor tiene un débito de 500.00 en FUNDING-USD y un crédito de 500.00 en su cuenta

Escenario: CA-02.2 Importe fuera de rango
  Dado que alice tiene una cuenta USD
  Cuando deposita 1000.01 USD
  Entonces recibe 400 con code VALIDATION_FAILED y el error en el campo amount

Escenario: CA-02.3 Moneda distinta
  Dado que alice tiene una cuenta USD
  Cuando deposita 100.00 EUR
  Entonces recibe 422 con code CURRENCY_MISMATCH
  Y su saldo no cambia

Escenario: CA-02.4 Límite diario bajo concurrencia
  Dado que la cuenta de alice no ha recibido depósitos hoy
  Cuando envía 6 depósitos simultáneos de 100.00, cada uno con una clave distinta
  Entonces exactamente 3 reciben 200 y los otros 3 reciben 422 con DEMO_DEPOSIT_LIMIT_REACHED
  Y su saldo es 300.00

Escenario: CA-02.5 Cuenta ajena
  Dado que bob tiene una cuenta
  Cuando alice intenta depositar en la cuenta de bob
  Entonces recibe 404 con code ACCOUNT_NOT_FOUND

Escenario: CA-02.6 Reintento con la misma clave
  Dado que alice depositó 500.00 con la clave K
  Cuando repite la misma petición con la clave K
  Entonces recibe la misma respuesta con Idempotent-Replayed: true
  Y su saldo sigue siendo 500.00

Escenario: CA-02.7 Funcionalidad desactivada
  Dado que los depósitos de demostración están desactivados
  Cuando alice intenta depositar
  Entonces recibe 404 con code NOT_FOUND
```

## Notas técnicas

- Se bloquea solo la fila de la cuenta del cliente. `FUNDING` es una cuenta de sistema sin saldo materializado (su saldo se calcula sumando asientos), así que no se convierte en un cuello de botella.
- El conteo diario se hace después de bloquear la cuenta, por eso dos depósitos simultáneos no pueden superar el límite.
- Las cuentas `FUNDING-USD` y `FUNDING-EUR` se crean con una migración de Flyway.

## Tareas de implementación

- [ ] Entidades `LedgerTransaction` y `LedgerEntry` (inmutables) y la regla de partida doble en el dominio.
- [ ] Migración Flyway de `ledger_transaction`, `ledger_entry` y de las cuentas de sistema.
- [ ] Caso de uso `MakeDemoDepositUseCase` y su servicio de aplicación.
- [ ] Propiedad `novicebank.demo.deposits.enabled` con `@ConfigurationProperties` validado.
- [ ] Pruebas de dominio para la partida doble y pruebas de integración para CA-02.1 a CA-02.7.
