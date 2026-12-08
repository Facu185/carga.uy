# Escalado horizontal, fase 2: broker JMS compartido

Objetivo: sacar Artemis del central a un broker propio con volumen, para repartir la ingesta entre
réplicas (ADR-0027). Rama `RoibethGarciaMac`. Sin commits (AGENTS.md: solo con pedido explícito).
Runner: Maven + JUnit 5 (no se ejecuta sin autorización explícita; AGENTS.md).

## Specs

- S1. ADR-0027 pasa a Aceptada: «p4 esta de acuerdo con tu recomendacion, sigamos con la fase 2».
  ADR-0008 conserva umbrales y política sin descarte; solo cambia dónde vive el broker.
- S2. Un servicio Artemis independiente con volumen persistente; todas las instancias del central se
  conectan a él. Las colas `cola_posiciones`, `cola_pesadas` y `cola_viajes_finalizados` dejan de
  declararse con `@JMSDestinationDefinition` y los nombres JNDI actuales se conservan.
- S3. `cola_posiciones` conserva la política actual: 5 intentos, espera 1 s ×2 hasta 30 s, DLQ,
  10 MiB y paginado.
- S4. `MonitorColaPosiciones` mide la profundidad de `cola_posiciones` en el broker compartido,
  así el umbral de ADR-0008 es global. Si no puede medir, no rechaza (comportamiento actual: -1).
- S5. Los nodos de tracking y el generador dejan de apuntar a una sola instancia; la ingesta se
  reparte entre réplicas.
- S6. Pruebas primero para la lógica nueva; documentación y comentarios actualizados. Validación
  real con broker y dos instancias pendiente de autorización.

## Tasks

| ID | Specs | Ruta | Estado | Evidencia |
| --- | --- | --- | --- | --- |
| T1 | S1 | inline | hecho | ADR-0027 Aceptada, nota en ADR-0008, índice |
| T2 | S4, S6 | inline | hecho (ejecutado en T6) | `LectorColaArtemisTest` (6) y `MonitorColaPosicionesTest` escritos antes; `LectorColaArtemis`, monitor sin JMX local |
| T3 | S2 | inline | hecho (ejecutado en T6) | `configure.cli` remoto; sin `@JMSDestinationDefinition` en 3 clases |
| T4 | S2, S3, S5 | inline | hecho (ejecutado en T6) | servicio `artemis` + volumen, `broker.properties`, ingesta por nginx; `docker compose config` OK |
| T5 | S6 | inline | hecho | solicitud, contratos §6, overlay; `git diff --check` y enlaces OK |
| T6 | S2-S5 | inline | hecho | Maven 13/13 y suite 581/581; entorno real: colas durables con 30 consumidores, politica aplicada, 5000/5000 repartidas, saturacion global 503, reinicio del broker + kill de instancia: 18500/18500, DLQ 0, 0 duplicados |

Ruta inline en todas: sin unidades paralelas independientes ni presupuesto de contexto que justifique un
escritor delegado.

## Log

- L1 (2026-12-07): «p4 esta de acuerdo con tu recomendacion, sigamos con la fase 2».
- L2: imagen elegida `apache/artemis:2.56.0-alpine` (el proyecto se renombró de ActiveMQ Artemis;
  2.57.0 tiene dos semanas). Profundidad por Jolokia HTTP (sin dependencias nuevas). Ingesta por el
  nginx del frontend: reparte por pedido; el `HttpClient` de los nodos mantiene una conexión y con
  `central-replicas` iría casi todo a una réplica.
- L3 (2026-12-08): T1-T5 escritos. Pruebas nuevas NO ejecutadas (AGENTS.md). Diagnosticos del IDE sin errores, no equivale a compilar. Pendiente T6 con autorizacion.
- L4 (2026-12-08): «autorizo solo para esta instancia que corras el programa para testear». T6 ejecutado. Efecto colateral: OOM en la VM de Docker (4 GB) mato cargauy-central-1 del usuario; se reinicio y responde 200.
- L5 (2026-12-08): «puedes verificar los warnings que mencionas y solucionarlos?». Verificados: (1) ingesta en fila detras de la medicion: real -> tryLock + timeout 500 ms; (2) claves default distintas: real pero no silencioso -> default alineado; (3) cola inexistente = 0: real -> -1; (4) DAO sin prueba JPA: cubierto por la prueba real de etapa 1, sin cambios; (5) drenar broker embebido: procedimiento en despliegue-elastic-cloud.md §9; (6) Prometheus: una caida desaparece en vez de up=0 -> panel de instancias activas y max() en la cola. Pruebas nuevas escritas, NO ejecutadas.
- L6 (2026-12-08): «autorizo solo para esta ocasion». Maven: LectorColaArtemisTest 7/7, MonitorColaPosicionesTest 8/8, suite carga-ejb 583/583. RED de las pruebas nuevas no observado (se escribieron antes del codigo, pero no se ejecutaron contra la version anterior).
