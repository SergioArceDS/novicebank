# ADR 0004: Keycloak como proveedor de identidad

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

El sistema necesita registro de usuarios, login, roles y tokens que todos los servicios puedan validar. Programar la autenticación desde cero es costoso y fácil de hacer mal (almacenamiento de contraseñas, rotación de claves, recuperación de cuenta). En la industria, esto lo resuelve un proveedor de identidad estándar.

## Decisión

- **Keycloak** es el proveedor de identidad. Emite tokens JWT mediante OpenID Connect, con el flujo Authorization Code con PKCE.
- El realm `novicebank`, sus roles (`CUSTOMER`, `OPERATOR`), clientes y usuarios de prueba se importan al arrancar desde un archivo del repositorio.
- Cada servicio es un *resource server*: valida firma, emisor, audiencia y expiración del token. El gateway también valida, pero no es la única barrera.
- El propietario de una cuenta es el claim `sub` del token. No hay un microservicio de usuarios en la v1.

## Alternativas consideradas

- **Spring Authorization Server:** obligaría a programar el registro, el login y la gestión de usuarios, y añadiría un servicio más que mantener sin aportar al dominio bancario.
- **Un `customer-service` propio que gestione usuarios:** duplicaría datos de Keycloak y habría que sincronizarlos, sin reglas de negocio propias. Tendrá sentido si se incorpora un alta con reglas, como KYC.
- **Servicios gestionados (Auth0, Okta, Cognito):** requieren cuenta externa y no funcionan sin conexión. Cognito se considerará en la fase de AWS.

## Consecuencias

- Los servicios no manejan contraseñas ni sesiones; solo validan tokens.
- Como todo sigue el estándar OAuth2/OIDC, cambiar de proveedor no requiere tocar los servicios.
- Keycloak es una de las piezas que más memoria consume en el entorno local.
