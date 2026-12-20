# ADR 0015: Exposición mínima del número de cuenta

- **Estado:** Aceptado
- **Fecha:** 2026-12-16

## Contexto

Un número de cuenta no es una credencial como el número de una tarjeta, que permite pagar y que PCI DSS obliga a tokenizar. El cliente lo comparte para recibir dinero. Aun así, es un dato financiero personal, y en algunos sistemas bancarios basta con él para iniciar un cargo.

El primer diseño de UC-05 tenía tres puntos débiles:

- La validación previa era un `GET` con el número de destino en la URL. Las URLs se registran en logs de acceso, proxies y atributos de las trazas.
- Las respuestas de transferencias devolvían el número de destino completo, aunque el cliente ya lo conoce.
- La validación previa respondía `ACCOUNT_NOT_ACTIVE` cuando el destino estaba congelado o cerrado, con lo que revelaba el estado de una cuenta ajena.

## Decisión

- **Nunca en la URL.** Las consultas que necesitan un número de cuenta usan `POST` con el dato en el cuerpo. La validación previa pasa a ser `POST /api/v1/transfer-eligibility-checks`.
- **Completo solo para su propietario**, en `/accounts`, porque lo necesita para recibir dinero.
- **Enmascarado en el resto de respuestas** (`********8559`): la contraparte en el extracto y el destino en las transferencias.
- **Completo solo donde es imprescindible** para operar: el cuerpo de la orden del cliente, la validación previa y el mensaje `PostInternalTransfer`.
- **Nunca completo en logs ni en atributos de traza** (RNF-04).
- **transfer-service no lo guarda completo.** La tabla `transfer` solo tiene el número enmascarado. El completo vive únicamente en el mensaje del outbox, que se borra 24 horas después de publicarse.
- **Una cuenta destino que no está activa se presenta como inexistente** (`DESTINATION_ACCOUNT_NOT_FOUND`). `ACCOUNT_NOT_ACTIVE` queda solo para la cuenta de origen, que es del propio cliente.

## Alternativas consideradas

- **Cifrar el número dentro del JSON.** TLS ya cifra la petición completa, y el cliente necesita leer el dato igualmente. Añade complejidad sin reducir la exposición.
- **Tokenizar el número**, como se hace con las tarjetas. Exige un servicio de tokenización que el riesgo de este dato no justifica.
- **Mantener el `GET` y confiar en no registrar las URLs.** Depende de que ninguna pieza (gateway, proxy, trazas) las registre nunca. Es más seguro no ponerlas.

## Consecuencias

- La validación previa deja de ser un `GET` aunque no modifique nada. Se puede reintentar igual, porque no tiene efectos.
- La validación previa sigue permitiendo comprobar qué números admiten transferencias (enumeración). Se mitiga con el dígito de control, con no revelar nada más que "puede recibir" y con el límite de peticiones por usuario: 10 transferencias por minuto, porque la validación previa solo se alcanza al crear una ([ADR 0026](0026-limite-de-peticiones-por-usuario-en-el-gateway.md)).
- En producción, el tráfico interno que lleva el número completo (HTTP entre servicios y Kafka) se protege con TLS y ACL (fase 6).
