# UC-01: Abrir una cuenta

| | |
|---|---|
| **Actor** | Cliente |
| **Fase** | 1 |
| **Servicio** | account-service |
| **Endpoint** | `POST /api/v1/accounts` |

## Objetivo

El cliente abre una cuenta en una moneda para empezar a operar. Es el punto de entrada de todos los demás casos de uso.

## Precondiciones

- El cliente tiene sesión iniciada en Keycloak con el rol `CUSTOMER`.

## Flujo principal

1. El cliente envía la moneda de la cuenta y una `Idempotency-Key`.
2. El sistema comprueba que la moneda está admitida y que el cliente no ha alcanzado el máximo de cuentas.
3. El sistema genera un número de cuenta único y crea la cuenta en estado `ACTIVE`, con saldo cero.
4. El sistema responde con la cuenta creada.

## Requisitos

| ID | Requisito (EARS) |
|---|---|
| RF-01.1 | Cuando un cliente solicite abrir una cuenta en una moneda admitida, el sistema debe crearla en estado `ACTIVE`, con saldo contable y disponible en cero y con el `sub` del token como propietario. |
| RF-01.2 | El sistema debe asignar a cada cuenta un número de 12 dígitos cuyo último dígito es de control (Luhn) y que es único en todo el banco. |
| RF-01.3 | Si el número generado ya existe, el sistema debe generar otro, hasta 5 intentos. Si los agota, debe responder `503`. |
| RF-01.4 | Si el cliente ya tiene 5 cuentas, el sistema debe rechazar la apertura con `ACCOUNT_LIMIT_REACHED`. |
| RF-01.5 | Cuando lleguen varias aperturas simultáneas del mismo cliente, el sistema debe garantizar que nunca supere el máximo de cuentas. |
| RF-01.6 | Si la moneda no está admitida, el sistema debe rechazar la petición con `UNSUPPORTED_CURRENCY`. |
| RF-01.7 | El sistema debe aplicar las reglas de `Idempotency-Key` de las convenciones de la API. |

## API

```http
POST /api/v1/accounts
Authorization: Bearer <token>
Idempotency-Key: 6f1c2b7e-3f7a-4b55-9a3e-0b8f7f6b2d11
Content-Type: application/json

{
  "currency": "USD"
}
```

```http
HTTP/1.1 201 Created
Location: /api/v1/accounts/0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f
Content-Type: application/json

{
  "id": "0d3e1c9a-8a8b-4b5e-9f3c-2a1b7c6d5e4f",
  "number": "482019375518",
  "currency": "USD",
  "status": "ACTIVE",
  "balance": "0.00",
  "availableBalance": "0.00",
  "openedAt": "2026-12-14T15:30:00Z"
}
```

## Errores

| HTTP | `code` | Causa |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Falta `currency` o no tiene tres letras |
| 422 | `UNSUPPORTED_CURRENCY` | La moneda no está entre las admitidas |
| 422 | `ACCOUNT_LIMIT_REACHED` | El cliente ya tiene 5 cuentas |
| 503 | `SERVICE_UNAVAILABLE` | No se pudo generar un número único tras 5 intentos |

Más los comunes: `401`, `403`, los de idempotencia y `500`.

## Criterios de aceptación

```gherkin
Escenario: CA-01.1 Apertura correcta
  Dado que alice tiene sesión iniciada y ninguna cuenta
  Cuando solicita abrir una cuenta en USD con una clave de idempotencia nueva
  Entonces recibe 201 con una cuenta ACTIVE en USD y saldo 0.00
  Y el número tiene 12 dígitos y un dígito de control Luhn válido
  Y la cabecera Location apunta a la nueva cuenta

Escenario: CA-01.2 Moneda no admitida
  Dado que alice tiene sesión iniciada
  Cuando solicita abrir una cuenta en JPY
  Entonces recibe 422 con code UNSUPPORTED_CURRENCY
  Y no se crea ninguna cuenta

Escenario: CA-01.3 Límite de cuentas
  Dado que alice ya tiene 5 cuentas
  Cuando solicita abrir otra
  Entonces recibe 422 con code ACCOUNT_LIMIT_REACHED

Escenario: CA-01.4 Límite bajo concurrencia
  Dado que alice tiene 4 cuentas
  Cuando envía 10 aperturas simultáneas, cada una con una clave distinta
  Entonces exactamente una recibe 201 y las otras 9 reciben 422
  Y alice tiene 5 cuentas en total

Escenario: CA-01.5 Reintento con la misma clave
  Dado que alice abrió una cuenta con la clave K
  Cuando repite la misma petición con la clave K
  Entonces recibe 201 con la misma cuenta y la cabecera Idempotent-Replayed: true
  Y sigue teniendo una sola cuenta nueva

Escenario: CA-01.6 Misma clave con otro contenido
  Dado que alice abrió una cuenta en USD con la clave K
  Cuando solicita una cuenta en EUR con la clave K
  Entonces recibe 422 con code IDEMPOTENCY_KEY_REUSED

Escenario: CA-01.7 Sin autenticación
  Dado que no hay token
  Cuando se solicita abrir una cuenta
  Entonces se recibe 401
```

## Notas técnicas

- El límite de cuentas se serializa por cliente con un bloqueo de PostgreSQL en la transacción (`pg_advisory_xact_lock` sobre el propietario). Contar y después insertar sin bloqueo permitiría superar el límite.
- Antes de usar un número generado se comprueba que no existe, hasta 5 intentos. La restricción `UNIQUE` es la última defensa ante una colisión simultánea, que con 10¹¹ combinaciones es improbable.
- `AccountNumber` es un value object del dominio que valida su formato y su dígito de control.

## Tareas de implementación

- [x] Value objects `AccountId`, `AccountNumber` (con Luhn) y `Money`, con pruebas unitarias. La moneda usa `java.util.Currency`, que ya valida los códigos ISO 4217.
- [x] Agregado `Account` con la regla de estado inicial.
- [x] Migración Flyway de `account` e `idempotency_record`.
- [x] Puerto de entrada `OpenAccountUseCase` y su servicio de aplicación.
- [x] Adaptador JPA y generador de números de cuenta.
- [x] Mecanismo de idempotencia en la capa de aplicación, reutilizable en UC-02 y UC-05 ([ADR 0012](../adr/0012-idempotencia-en-la-capa-de-aplicacion.md)).
- [x] Controlador REST y manejo de errores con Problem Details.
- [x] Pruebas de integración con Testcontainers para CA-01.1 a CA-01.7.
