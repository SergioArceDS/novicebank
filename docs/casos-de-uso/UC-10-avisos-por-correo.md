# UC-10: Avisar por correo de las transferencias

| | |
|---|---|
| **Actor** | Sistema (notification-service). El beneficiario es el cliente |
| **Fase** | 5 |
| **Servicios** | transfer-service (publica los hechos), notification-service (envía los correos), Keycloak (directorio de usuarios) y Mailpit (servidor de correo local) |
| **Endpoints** | Ninguno público. notification-service consulta `GET /admin/realms/novicebank/users/{id}` en Keycloak |
| **Mensajes** | `TransferCompleted`, `TransferRejected` y `TransferUnderReview` en `transfer.events.v1` |

## Objetivo

Hasta ahora, el cliente solo se entera de cómo acabó una transferencia si la consulta (UC-06), y quien recibe dinero solo lo ve en su extracto. Con este caso de uso, **el sistema avisa al cliente por correo** sin que tenga que preguntar.

notification-service es un consumidor de eventos que no participa en ninguna decisión sobre el dinero. transfer-service no sabe que existe: publica hechos y cualquiera puede escucharlos. Si notification-service o el servidor de correo están caídos, las transferencias siguen funcionando y los correos salen cuando vuelven.

En local, los correos van a **Mailpit**, un servidor SMTP de pruebas con una web donde se ven los mensajes. Nada sale a internet. La decisión está en el [ADR 0022](../adr/0022-avisos-por-correo-con-mailpit.md).

## Precondiciones

- Los clientes tienen una dirección de correo en Keycloak. Los usuarios de demostración usan el dominio `novicebank.test`.

## Flujo principal

1. Una transferencia llega a un estado final o a `MANUAL_REVIEW`.
2. En la misma transacción que el cambio de estado, transfer-service guarda el evento en el outbox, que lo publica en `transfer.events.v1`.
3. notification-service consume el evento y, en una sola transacción, guarda el `messageId` en la inbox y crea un aviso `PENDING` por cada destinatario. No llama a nadie mientras consume.
4. El **despachador de correos** reclama los avisos pendientes, obtiene la dirección de cada destinatario de Keycloak, compone el correo y lo envía por SMTP.
5. Marca el aviso como `SENT`.

### Flujos alternativos

- **3a. El evento se entrega dos veces:** la inbox lo descarta y no se crean avisos duplicados.
- **3b. notification-service está caído:** los eventos esperan en Kafka y se procesan al volver.
- **4a. El servidor de correo o Keycloak no responden:** el aviso sigue `PENDING` y se reintenta con backoff. Si se agotan los reintentos, pasa a `FAILED` y se registra una alerta.
- **4b. El destinatario no tiene correo o está desactivado en Keycloak:** el aviso pasa a `SKIPPED` y se registra en el log, sin reintentos.
- **5a. notification-service cae después de que el servidor acepte el correo y antes de marcarlo `SENT`:** al volver, lo reenvía. El cliente puede recibir ese correo dos veces. Ver la sección de garantías.

## Avisos

| Aviso | Destinatario | Evento de origen | Asunto |
|---|---|---|---|
| `TRANSFER_SENT` | Quien inició la transferencia | `TransferCompleted` | `Your transfer was sent` |
| `TRANSFER_RECEIVED` | El propietario de la cuenta destino, solo en transferencias internas | `TransferCompleted` | `You received a transfer` |
| `TRANSFER_REJECTED` | Quien inició la transferencia | `TransferRejected` | `Your transfer was not completed` |
| `TRANSFER_UNDER_REVIEW` | Quien inició la transferencia | `TransferUnderReview` | `Your transfer is under review` |

- Una transferencia interna entre dos cuentas del mismo cliente genera `TRANSFER_SENT` y `TRANSFER_RECEIVED`, porque son dos hechos distintos para él.
- No se avisa de la apertura de cuentas, de los depósitos de demostración ni de que una transferencia se aceptó y está `PENDING`: la respuesta `202` ya lo dice.

## Contenido de los correos

Texto plano y en inglés, con lo mínimo para que el cliente reconozca la operación:

```text
From: NoviceBank <no-reply@novicebank.test>
To: alice@novicebank.test
Subject: Your transfer was not completed

Hello,

Your transfer of 250.00 USD to account ****1937 (bank ACMEBK01) was not completed.
Reason: the beneficiary account does not exist.
The funds are available in your account again.

Reference: 1f2e3d4c-5b6a-4798-8a7b-6c5d4e3f2a1b
Date: 2026-12-20 10:15 UTC

This is an automated message. Please do not reply.
```

- **Solo importe, moneda, fecha, número enmascarado, banco destino y referencia.** Un correo puede reenviarse o acabar en manos equivocadas, así que nunca lleva números completos, saldos ni nombres.
- El motivo de rechazo se traduce a una frase clara a partir de su código.
- `TRANSFER_UNDER_REVIEW` explica que los fondos siguen retenidos mientras se revisa la transferencia.
- **Sin motor de plantillas:** con cuatro avisos de texto plano, una clase por aviso basta y no añade dependencias.

## Requisitos

### transfer-service

| ID | Requisito (EARS) |
|---|---|
| RF-10.1 | Cuando una transferencia pase a `COMPLETED`, el sistema debe guardar `TransferCompleted` en el outbox en la misma transacción. En las internas, debe incluir el propietario y la cuenta destino recibidos en `InternalTransferPosted`. |
| RF-10.2 | Cuando una transferencia pase a `REJECTED`, el sistema debe guardar `TransferRejected` con el motivo en la misma transacción. |
| RF-10.3 | Cuando una transferencia pase a `MANUAL_REVIEW`, el sistema debe guardar `TransferUnderReview` en la misma transacción. |
| RF-10.4 | Los eventos de `transfer.events.v1` nunca deben llevar el número de cuenta destino completo ni direcciones de correo. |

### notification-service

| ID | Requisito (EARS) |
|---|---|
| RF-10.5 | Cuando reciba un evento de `transfer.events.v1`, el sistema debe crear en una sola transacción un aviso `PENDING` por cada destinatario de la tabla de avisos y guardar el `messageId` en la inbox. |
| RF-10.6 | Cuando reciba un mensaje cuyo `messageId` ya está en la inbox, el sistema debe descartarlo sin efectos. Una restricción única por evento, destinatario y tipo de aviso lo garantiza como última defensa. |
| RF-10.7 | Mientras haya avisos `PENDING` cuyo próximo intento haya vencido, el despachador debe reclamarlos en una transacción corta, enviarlos fuera de ella y registrar el resultado en otra transacción. |
| RF-10.8 | El sistema debe obtener la dirección de correo del destinatario de Keycloak, autenticándose con su propia cuenta de servicio (*client credentials*), y guardarla en una caché en memoria de 10 minutos. |
| RF-10.9 | Si el servidor de correo o Keycloak fallan, el sistema debe reintentar el aviso con backoff exponencial desde 10 s hasta 10 minutos, con jitter. Al pasar 24 horas desde su creación, debe marcarlo `FAILED`, registrar una alerta y contarlo en la métrica `notifications.failed`. |
| RF-10.10 | Si el destinatario no existe en Keycloak, no tiene correo o está desactivado, el sistema debe marcar el aviso `SKIPPED` sin reintentarlo. |
| RF-10.11 | El sistema nunca debe registrar en logs ni en trazas direcciones de correo ni números de cuenta completos. Identifica cada aviso por su id, su tipo y el `transferId`. |
| RF-10.12 | Si un mensaje de Kafka falla por un error técnico, el sistema debe reintentarlo con backoff y, al agotar los reintentos, enviarlo a `transfer.events.v1-dlt`. |
| RF-10.13 | El sistema debe borrar los avisos en estado final con más de 30 días y los registros de la inbox con más de 14 días. |

## Garantías

| Aspecto | Garantía |
|---|---|
| Evento a aviso | Efecto único: inbox y restricción única |
| Aviso a correo | Al menos una vez. Si el proceso cae entre la aceptación del servidor y el cambio a `SENT`, el correo se repite |
| Independencia | Una caída de notification-service, de Keycloak o del servidor de correo no afecta a ninguna transferencia |

**Por qué no se puede garantizar un solo correo:** el envío por SMTP no participa en la transacción de la base de datos y no se puede deshacer. El servidor de correo tampoco deduplica. Se puede reducir la ventana, marcando el aviso justo después del envío, pero no eliminarla. Es el mismo límite que tiene cualquier efecto externo, y es mejor un correo repetido que uno perdido.

## Criterios de aceptación

```gherkin
Escenario: CA-10.1 Avisos de una transferencia interna
  Dado que alice transfiere 150.00 USD a bob y la transferencia termina COMPLETED
  Entonces Mailpit recibe un correo "Your transfer was sent" para alice@novicebank.test
  Y un correo "You received a transfer" para bob@novicebank.test
  Y ninguno contiene un número de cuenta completo

Escenario: CA-10.2 Aviso de rechazo
  Dado que una transferencia de alice termina REJECTED por INSUFFICIENT_FUNDS
  Entonces Mailpit recibe un correo "Your transfer was not completed" para alice con el motivo en texto claro

Escenario: CA-10.3 Aviso de revisión manual
  Dado que una transferencia interbancaria de alice pasa a MANUAL_REVIEW
  Entonces Mailpit recibe un correo "Your transfer is under review" para alice

Escenario: CA-10.4 Interbancaria completada
  Dado que una transferencia interbancaria de alice termina COMPLETED
  Entonces solo alice recibe un correo

Escenario: CA-10.5 Evento duplicado
  Dado que TransferCompleted se entrega dos veces a notification-service
  Cuando se procesan ambas entregas
  Entonces alice recibe un solo correo "Your transfer was sent"

Escenario: CA-10.6 Servidor de correo caído
  Dado que Mailpit está detenido
  Cuando alice transfiere a bob
  Entonces la transferencia termina COMPLETED igualmente
  Y los avisos siguen PENDING
  Y cuando Mailpit vuelve, cada correo se entrega una vez

Escenario: CA-10.7 notification-service caído
  Dado que notification-service está detenido
  Cuando alice transfiere a bob
  Entonces la transferencia termina COMPLETED igualmente
  Y cuando notification-service vuelve, ambos reciben su correo

Escenario: CA-10.8 Keycloak no responde
  Dado que Keycloak no responde a notification-service
  Cuando llega un evento
  Entonces el aviso sigue PENDING y se envía cuando Keycloak vuelve

Escenario: CA-10.9 Destinatario sin correo
  Dado que el destinatario no tiene correo en Keycloak
  Cuando llega un evento para él
  Entonces el aviso pasa a SKIPPED y no se reintenta

Escenario: CA-10.10 Sin datos personales en los logs
  Cuando se envían los correos de CA-10.1
  Entonces los logs de notification-service no contienen direcciones de correo ni números de cuenta completos
```

## Requisitos no funcionales

- En local, el 95 % de los correos llega a Mailpit menos de 5 s después de que la transferencia cambie de estado.
- El índice parcial sobre los avisos `PENDING`, ordenado por próximo intento, sostiene el despachador.

## Seguridad

- **Cuenta de servicio con el mínimo permiso:** el cliente `notification-service` de Keycloak solo tiene el rol `view-users`. No puede crear, modificar ni borrar usuarios. Su secreto se lee de `.env`, como el resto de credenciales locales.
- **Sin datos personales en Kafka:** los eventos llevan el `sub` del cliente, no su correo. La dirección solo vive en Keycloak y en la caché en memoria de notification-service.
- **Sin API pública:** notification-service solo expone Actuator (`health` e `info`). El gateway no tiene ruta hacia él.

## Notas técnicas

- **Por qué un despachador y no el envío desde el consumidor:** un servidor de correo lento bloquearía la partición de Kafka, y un fallo obligaría a reintentar todo el mensaje. Es el mismo patrón que el despachador de pagos de UC-07 y el publicador del outbox: guardar primero y actuar después, con reclamo por `FOR UPDATE SKIP LOCKED`.
- **Por qué Keycloak y no los eventos:** poner el correo en los eventos lo copiaría en Kafka, en sus réplicas y en cada consumidor. Consultarlo cuando hace falta mantiene un único sitio con los datos personales, a costa de una dependencia síncrona que está fuera del camino del dinero.
- **Por qué Mailpit:** se ejecuta en un contenedor, no envía nada fuera del equipo, tiene una web para ver los correos y una API HTTP que usan las pruebas. Keycloak puede usar el mismo servidor para sus propios correos, como el de recuperación de contraseña.
- **Qué pasaría si se quitara:** el cliente tendría que consultar sus transferencias para saber cómo acabaron, y el destinatario de una interna no se enteraría hasta revisar su extracto.

## Tareas de implementación

### transfer-service

- [ ] Publicación de `TransferCompleted`, `TransferRejected` y `TransferUnderReview` por el outbox, con sus contratos en `contracts/kafka/`.

### notification-service

- [ ] Módulo nuevo con `notification_db`, migraciones Flyway, registro en Eureka y Actuator.
- [ ] Consumidor de `transfer.events.v1` con inbox, reintentos y DLT.
- [ ] Tabla de avisos con estado, próximo intento y restricción única por evento, destinatario y tipo.
- [ ] Despachador con reclamo por `SKIP LOCKED`, envío con `spring-boot-starter-mail` y backoff.
- [ ] Cliente de la API de administración de Keycloak con *client credentials* y caché de direcciones.
- [ ] Composición de los cuatro avisos en texto plano.
- [ ] Purga programada de avisos e inbox, y métrica `notifications.failed`.

### Infraestructura

- [ ] Mailpit en `compose.yaml`, con SMTP en el puerto 1025 y la web en el 8025, publicados solo en `127.0.0.1`.
- [ ] Cliente `notification-service` con cuenta de servicio y rol `view-users` en el realm, y servidor SMTP de Keycloak apuntando a Mailpit.

### Pruebas

- [ ] Pruebas de integración con Mailpit en Testcontainers y la API de Keycloak simulada con WireMock para CA-10.2, CA-10.5, CA-10.8, CA-10.9 y CA-10.10.
- [ ] Pruebas de punta a punta para CA-10.1, CA-10.3, CA-10.4, CA-10.6 y CA-10.7, comprobando los correos con la API HTTP de Mailpit.
