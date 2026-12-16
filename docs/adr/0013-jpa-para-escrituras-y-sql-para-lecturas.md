# ADR 0013: JPA para el modelo de escritura y SQL para las lecturas y PostgreSQL

- **Estado:** Aceptado
- **Fecha:** 2026-12-15

## Contexto

account-service guarda agregados con reglas (cuentas y asientos contables). También usa funciones propias de PostgreSQL: bloqueos consultivos, `ON CONFLICT`, `set_config` y consultas paginadas por cursor con filtros opcionales.

## Decisión

- **Spring Data JPA para el modelo de escritura.** Las entidades JPA viven en `infrastructure/out/persistence` y se traducen a objetos de dominio y desde ellos. El dominio no conoce JPA. El bloqueo pesimista de la cuenta usa `@Lock(PESSIMISTIC_WRITE)`, que genera `SELECT ... FOR UPDATE`.
- **`JdbcClient` para las lecturas y las operaciones propias de PostgreSQL:** el extracto, el almacén de idempotencia y el bloqueo consultivo `pg_advisory_xact_lock`. Comparte la conexión y la transacción con JPA.
- **`ddl-auto: validate`.** Flyway es el único responsable del esquema e Hibernate solo comprueba que las entidades encajan con él.

## Alternativas consideradas

- **Solo JPA.** Las consultas con filtros opcionales y las sentencias específicas de PostgreSQL acaban siendo consultas nativas en cadenas, con peor legibilidad que el SQL directo.
- **Solo JDBC.** Es viable, pero el proyecto pretende mostrar el uso habitual de JPA y su separación del dominio.

## Consecuencias

- Hay dos estilos de acceso a datos en el mismo servicio. Cada uno tiene un uso claro: los agregados se escriben con JPA y las proyecciones de lectura con SQL.
- Las entidades de asientos son `@Immutable`: Hibernate nunca genera `UPDATE` sobre ellas, coherente con la regla de que un asiento se corrige con otro asiento.
