# ADR 0001: Registrar las decisiones con ADR

- **Estado:** Aceptado
- **Fecha:** 2026-12-14

## Contexto

NoviceBank es un proyecto de referencia para personas que empiezan en backend. Además del código, debe mostrar el razonamiento que hay detrás. En una entrevista importa tanto el "por qué" como el "qué".

## Decisión

Cada decisión que afecte a la estructura del sistema, a sus dependencias o a sus contratos se documenta como un ADR en `docs/adr/`, con este formato: contexto, decisión, alternativas consideradas y consecuencias.

## Consecuencias

- El historial de decisiones queda junto al código y versionado con él.
- Un ADR aceptado no se reescribe. Si la decisión cambia, otro ADR la reemplaza.
- Escribirlos tiene un coste, así que solo se registran decisiones que alguien podría cuestionar con razón.
