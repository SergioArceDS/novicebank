# Casos de uso

Especificación funcional de NoviceBank, organizada por fases. Cada caso de uso contiene:

- **Requisitos en formato EARS:** frases del tipo "Cuando ocurre X, el sistema debe Y". Cada una es comprobable.
- **Contrato de la API:** con ejemplos de petición y respuesta.
- **Errores:** con su código HTTP y su `code`.
- **Criterios de aceptación:** en formato Dado / Cuando / Entonces. Cada criterio se convierte en una prueba automatizada.
- **Tareas de implementación.**

Las reglas comunes (autenticación, importes, idempotencia, errores y paginación) están en [`docs/api/convenciones.md`](../api/convenciones.md). Los mensajes de Kafka, en [`docs/api/mensajes.md`](../api/mensajes.md).

## Actores

| Actor | Rol en Keycloak | Descripción |
|---|---|---|
| Cliente | `CUSTOMER` | Persona que abre cuentas y mueve su dinero |
| Operador | `OPERATOR` | Empleado que resuelve transferencias en revisión manual (fase 4) |
| Sistema | — | Procesos internos: consumidores de Kafka, conciliación y vigilantes |

### Usuarios de demostración

El realm de Keycloak se importa con estos usuarios. Las contraseñas están en `.env.example` y solo sirven en local.

| Usuario | Rol |
|---|---|
| `alice` | `CUSTOMER` |
| `bob` | `CUSTOMER` |
| `oscar` | `OPERATOR` |

## Parámetros de negocio

Son configurables por variable de entorno. Estos son sus valores por defecto:

| Parámetro | Valor |
|---|---|
| Monedas admitidas | `USD`, `EUR` |
| Cuentas por cliente | Máximo 5 |
| Importe por depósito de demostración | Máximo 1.000,00 |
| Depósitos de demostración por cuenta | Máximo 3 por día natural (UTC) |
| Importe por transferencia | Máximo 10.000,00 |
| Longitud del concepto | Máximo 140 caracteres |
| Retención de claves de idempotencia | 24 horas |
| Primera consulta de conciliación | 5 s después del timeout de la red |
| Límite de conciliación | 15 minutos |
| Reintentos de un aviso por correo | Durante 24 horas |
| Retención de avisos en estado final | 30 días |
| Retención de la inbox de notification-service | 14 días |

## Índice

| ID | Caso de uso | Fase | Servicios | Estado |
|---|---|---|---|---|
| [UC-01](UC-01-abrir-cuenta.md) | Abrir una cuenta | 1 | account | Implementado |
| [UC-02](UC-02-deposito-de-demostracion.md) | Recibir un depósito de demostración | 1 | account | Implementado |
| [UC-03](UC-03-consultar-cuentas-y-saldo.md) | Consultar cuentas y saldo | 1 | account | Implementado |
| [UC-04](UC-04-consultar-extracto.md) | Consultar el extracto | 1 | account | Implementado |
| [UC-05](UC-05-transferencia-interna.md) | Transferir a otra cuenta de NoviceBank | 2 | transfer, account | Implementado |
| [UC-06](UC-06-consultar-transferencias.md) | Consultar transferencias | 2 | transfer | Implementado |
| [UC-07](UC-07-transferencia-interbancaria.md) | Transferir a otro banco | 4 | transfer, account, red externa | Implementado |
| [UC-08](UC-08-conciliar-transferencia.md) | Conciliar una transferencia sin confirmar | 4 | transfer, red externa | Implementado |
| [UC-09](UC-09-resolver-revision-manual.md) | Resolver una transferencia en revisión manual | 4 | transfer, red externa | Implementado |
| [UC-10](UC-10-avisos-por-correo.md) | Avisar por correo de las transferencias | 5 | notification, transfer | Implementado |

Los casos de las fases 4 y 5 se especificaron al cerrar la fase 3, con lo aprendido hasta entonces.

## Requisitos no funcionales comunes

| ID | Requisito |
|---|---|
| RNF-01 | El sistema debe mantener los cinco invariantes de [`arquitectura.md`](../arquitectura.md#invariantes-del-sistema) bajo concurrencia, reintentos y caídas de cualquier servicio. |
| RNF-02 | En el entorno local, las consultas deben responder en menos de 200 ms en el percentil 95. |
| RNF-03 | En el entorno local, el 95 % de las transferencias internas debe llegar a un estado final en menos de 2 s. |
| RNF-04 | Los logs no deben contener tokens, contraseñas ni números de cuenta completos. |
| RNF-05 | Cada cambio de saldo debe ser trazable hasta la petición o el mensaje que lo originó. |
| RNF-06 | Las migraciones de base de datos deben aplicarse con Flyway al arrancar, sin pasos manuales. |
