# ADR-0027 — Broker JMS compartido para ejecutar el central en varias réplicas

**Estado:** Aceptada (acuerdo de P4 confirmado por el usuario el 2026-12-07); modifica
[ADR-0008](0008-volumen-y-saturacion-de-tracking.md)
**Fecha:** 2026-12-07

## Contexto

El [informe de performance](../informe-performance.md) recomienda escalar el central horizontalmente.
La etapa 1 de la [solicitud de escalado](../solicitud-escalado-horizontal.md) ya permite levantar
réplicas detrás de nginx (`docker-compose.escalado.yml`), pero **la ingesta de tracking sigue en una
sola instancia**, porque:

- Cada central levanta su propio Artemis embebido (`messaging-activemq/server=default` en
  `docker/central/configure.cli`); las colas se declaran con `@JMSDestinationDefinition`.
- El contenedor del central no tiene volumen: si se recrea, se pierde el journal con los mensajes
  pendientes.
- `MonitorColaPosiciones` mide la saturación por JMX local; con N réplicas el umbral real sería
  N × `TRACKING_COLA_UMBRAL_ALTO` y cada réplica respondería 503 por su cuenta.

Los consumidores ya son idempotentes (`ON CONFLICT` sobre `id_evento`, `id_pesada` y `hecho`), así que
una entrega repetida entre réplicas no duplica filas.

## Decisión

- Un **Artemis independiente** (servicio `artemis` en Compose, imagen `apache/artemis`) con
  **volumen persistente** para el journal.
- Todas las réplicas se conectan por `remote-connector` y una `pooled-connection-factory` configurada en
  `configure.cli`; productores y MDB usan esa fábrica.
- Las colas (`cola_posiciones`, fin de viaje, pesajes) se declaran en el broker y se quitan las
  `@JMSDestinationDefinition` locales.
- `MonitorColaPosiciones` mide la profundidad en el broker compartido (Jolokia, la API HTTP de gestión
  de Artemis, sin dependencias nuevas), así el umbral de
  [ADR-0008](0008-volumen-y-saturacion-de-tracking.md) vuelve a ser global.
- Los nodos de tracking y el generador envían por el nginx del frontend, que reparte cada pedido entre
  las réplicas. Apuntar a `central-replicas` repartiría mal: el `HttpClient` de Java reutiliza una
  conexión y casi todo iría a la misma réplica.

## Alternativas consideradas

- **Separar roles** (una instancia de ingesta con broker embebido y volumen, N réplicas de API): más
  rápida, pero el aviso de fin de viaje y las pesadas se siguen encolando en el broker local de cada
  réplica de API, sin volumen. Sirve como paso intermedio, no como solución.
- **Clúster de Artemis embebido** entre los WildFly: evita un servicio nuevo, pero agrega descubrimiento
  y redistribución de mensajes entre nodos, más difícil de operar y probar en este proyecto.
- **Mantener una sola instancia**: no alcanza el pico estimado en el informe de performance.

## Consecuencias

- Se gana: ingesta repartida entre réplicas, mensajes que sobreviven a recrear un central y un umbral
  de saturación único.
- Se pierde: un servicio más que operar y monitorear; el broker pasa a ser un punto único de falla
  salvo que se configure en alta disponibilidad.
- Pendiente: acuerdo con P4, prueba de carga con dos réplicas y caída de una réplica sin pérdida de
  mensajes, y actualizar ADR-0008.
