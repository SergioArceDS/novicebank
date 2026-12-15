# ADR 0010: Idioma del proyecto y uso del repositorio

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

El proyecto se dirige a desarrolladores que empiezan, muchos de habla hispana, y debe servir también como portafolio ante empresas internacionales.

## Decisión

- **Código en inglés:** clases, métodos, variables, endpoints, mensajes de commit, nombres de topics y tablas.
- **Documentación en español:** arquitectura, ADR y casos de uso.
- **README en ambos idiomas:** `README.md` en inglés y `README.es.md` en español, enlazados entre sí.
- **Proyecto terminado y documentado:** no es una plantilla con ejercicios. Cada fase termina con una etiqueta Git (`phase-0`, `phase-1`, …) para que se pueda recorrer la evolución del diseño.

## Consecuencias

- El código se lee como el de cualquier equipo profesional.
- Los mensajes de error de la API están en inglés, porque forman parte del contrato.
- Cada etiqueta Git debe dejar el sistema compilando, con las pruebas en verde y documentado.
