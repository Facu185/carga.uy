# Solicitud de coordinación: escalado horizontal del central

**Fecha:** 2026-12-07  
**Destinatarios:** responsable de despliegue e infraestructura, referente de P4
(ingesta de tracking y JMS, [ADR-0008](decisiones/0008-volumen-y-saturacion-de-tracking.md))
y responsables de las pantallas JSF del ABM. La distribución de responsabilidades
está en [frentes](frentes.md).

## Qué necesitamos

Se solicita acordar y preparar lo necesario para ejecutar el **central**
(WildFly: `carga-ear`, `carga-ejb`, `carga-web`) en **varias réplicas detrás
de un balanceador**, como recomienda el
[informe de performance](informe-performance.md) para el pico estimado.

**Estado:** la **etapa 1** (puntos 4 a 7) está aplicada y se probó el 2026-12-07
con dos instancias del central (ver [resultados](#resultados-de-la-prueba-con-dos-instancias)). La **etapa 2**
(puntos 1 y 2, broker compartido) está implementada según
[ADR-0027](decisiones/0027-broker-jms-compartido-para-replicas.md), aceptado con P4, y se
probó el 2026-12-08 (ver [etapa 2](#etapa-2-implementada)). El punto 3 se resuelve
con afinidad y el 8 sigue pendiente.

## Etapa 1 aplicada

| Cambio | Archivos |
| --- | --- |
| Alta del administrador inicial serializada con `pg_advisory_xact_lock`; la réplica que pierde la carrera no falla | `CuentaInternaDAO.guardarSiNoHayCuentas`, `InicializadorAdmin`, prueba nueva `InicializadorAdminTest` |
| Réplicas sin puertos publicados y con las agendas apagadas; `central` sigue igual | [`docker-compose.escalado.yml`](../docker-compose.escalado.yml) (nuevo), alias `central-replicas` en [`docker-compose.yml`](../docker-compose.yml) |
| nginx reparte `/carga/` entre réplicas con afinidad por cookie (`carga_afinidad`) para las vistas JSF y chequeo de salud pasivo | [`carga-front/nginx.conf`](../carga-front/nginx.conf); imagen fijada en `nginx:1.28-alpine` porque `server ... resolve` exige nginx ≥ 1.27.3 |
| Prometheus descubre todas las réplicas por DNS | [`docker/monitoreo/prometheus.yml`](../docker/monitoreo/prometheus.yml) |

Uso: `CENTRAL_REPLICAS_EXTRA=2 docker compose -f docker-compose.yml -f docker-compose.escalado.yml up -d --build`.

Límites de la etapa 1:

- Con la etapa 1 sola, la ingesta iba **solo a `central`**; la etapa 2 la reparte.
- Las vistas JSF siguen dependiendo de la réplica: si esa réplica cae, el usuario
  pierde la pantalla abierta y vuelve a ingresar.
- Las réplicas no heredan los límites de `docker-compose.performance.yml`, que solo
  ajusta `central`; para medir hay que agregarlos también a `central-replica`.
- Guardar el estado JSF en el cliente no alcanza: los beans `@ViewScoped` de Mojarra
  se guardan en la sesión de todos modos.
- nginx usa `hash` **sin** `consistent`: en nginx 1.28 open source, `consistent`
  combinado con `resolve` vuelve en silencio a round-robin (se comprobó en la prueba).
  Al agregar o quitar réplicas se reasignan más navegadores.

## Resultados de la prueba con dos instancias

Entorno aislado (`central` + 1 réplica, base vacía, otros puertos), sobre nginx 1.28.3
y WildFly 41. Se desmontó al terminar.

| Prueba | Resultado |
| --- | --- |
| `InicializadorAdminTest` y `AltaInicialConcurrentePostgresTest` (Maven, PostgreSQL real) | 7 de 7 pasan |
| `nginx -t` | Configuración válida |
| Arranque simultáneo con base vacía | Ambas despliegan; una crea el administrador, la otra registra que otra réplica lo creó; 1 sola cuenta |
| 20 logins API sin cookie | Repartidos 10/10 |
| 20 logins API con la misma cookie | 20/20 a la misma instancia (tras quitar `consistent`) |
| 5 postbacks JSF en la misma vista | 5/5 correctos; el mismo postback directo a la otra instancia da `ViewExpiredException` |
| Caída de la réplica con la sesión | 25/25 logins API con 200, sin 502; la vista JSF abierta se pierde y, al recargar, sigue autenticado |

No se probó con carga sostenida ni la ingesta de tracking repartida (depende de la etapa 2).

## Etapa 2 implementada

| Cambio | Archivos |
| --- | --- |
| Servicio `artemis` (`apache/artemis:2.56.0-alpine`) con volumen `artemis-datos`; el central espera a que esté sano | [`docker-compose.yml`](../docker-compose.yml) |
| Política de `cola_posiciones` (5 intentos con espera creciente, DLQ, paginado) movida al broker | [`docker/artemis/broker.properties`](../docker/artemis/broker.properties) |
| WildFly sin broker embebido: conector remoto, `activemq-ra` y colas `external-jms-queue` con los mismos nombres JNDI | [`docker/central/configure.cli`](../docker/central/configure.cli); se quitaron las `@JMSDestinationDefinition` de `PosicionMDB`, `FinDeViajeMDB` y `SincronizacionPesajesBean` |
| Saturación global: `MonitorColaPosiciones` lee la profundidad en el broker por Jolokia | `LectorColaArtemis` (nuevo) y pruebas `LectorColaArtemisTest`, `MonitorColaPosicionesTest` |
| Tracking y generador envían por nginx, que reparte cada pedido entre instancias | `docker-compose.yml`, [contratos](contratos.md#6-variables-de-entorno) |

### Resultados de la etapa 2 (2026-12-08)

Entorno aislado con `apache/artemis:2.56.0-alpine` y dos instancias del central; se
desmontó al terminar.

| Prueba | Resultado |
| --- | --- |
| Pruebas nuevas y suite de `carga-ejb` (Maven) | 13/13 nuevas; suite 581/581 |
| Broker | Sano por healthcheck; aplica `broker.properties` (5 intentos, 1 s ×2 hasta 30 s, DLQ, 10 MiB, `PAGE`) |
| Colas | Las 3 durables, con 30 consumidores cada una (15 MDB por instancia) |
| Ingesta repartida | 5000 posiciones por nginx: ~2500 por instancia; 5000/5000 en la base |
| Saturación global | Con la cola pausada, ambas instancias ven la misma profundidad (18506) y responden `503` con `Retry-After: 30` |
| Reinicio del broker con 18500 pendientes, y caída abrupta de una instancia mientras se vaciaba la cola | 18500/18500 en la base, 0 en la DLQ, 0 duplicados |
| Reenvío del mismo lote 3 veces | 500 filas, sin duplicados |

Advertencia operativa: con 4 GB en la VM de Docker, el entorno de prueba más otro entorno
completo agotaron la memoria y el kernel mató el central del otro entorno. Para probar
réplicas en una notebook, conviene bajar el otro entorno o darle más memoria a Docker.

Antes de desplegar en un entorno con datos: vaciar `cola_posiciones` del broker embebido
anterior. Ese broker no tenía volumen y sus mensajes pendientes no se migran.

## Situación actual verificada

Lo que **ya funciona** con varias réplicas:

- **Autenticación sin estado por nodo.** El JWT usa HS256 con `JWT_SECRET` del
  entorno ([`TokenService.java`](../carga-ejb/src/main/java/uy/edu/fing/tse/carga/ejb/seguridad/TokenService.java)).
  El state, nonce y PKCE de ID Uruguay viajan firmados en una cookie. La
  revocación de sesiones se consulta en la base en cada pedido.
- **Consumidores JMS idempotentes.** Posiciones, eventos, pesadas y casos de
  fiscalización se insertan con `ON CONFLICT` sobre columnas `UNIQUE`.
- **Concurrencia en la base.** Las operaciones críticas usan `PESSIMISTIC_WRITE`
  y `pg_advisory_xact_lock` ([ADR-0005](decisiones/0005-autorizacion-y-concurrencia-de-guias.md)),
  que se resuelven en PostgreSQL y no dependen de la instancia.
- **Flyway** serializa `migrate` con un bloqueo de PostgreSQL; varias réplicas
  arrancando a la vez no aplican dos veces la misma migración (comportamiento
  documentado de Flyway, no probado aquí).
- **Sin archivos locales ni conexiones persistentes.** No hay escrituras a disco
  (salvo el journal de Artemis), ni SSE ni WebSocket. Los logs salen por consola.

## Qué impide escalar hoy

| # | Tema | Evidencia | Problema con N réplicas | Propuesta a acordar |
| --- | --- | --- | --- | --- |
| 1 | **Broker JMS embebido, uno por réplica** | [`configure.cli`](../docker/central/configure.cli) configura `messaging-activemq/server=default`; las colas se declaran con `@JMSDestinationDefinition`; el central no tiene volumen en [`docker-compose.yml`](../docker-compose.yml) | Cada réplica encola y consume solo lo suyo. Si se recrea un contenedor, **se pierden los mensajes pendientes** | Broker Artemis externo (o clúster) con almacenamiento persistente, compartido por todas las réplicas |
| 2 | **Control de saturación local** | [`MonitorColaPosiciones.java`](../carga-ejb/src/main/java/uy/edu/fing/tse/carga/ejb/jms/MonitorColaPosiciones.java) lee `MessageCount` por JMX local (umbral 18000) | El límite real pasa a ser N × 18000 y una réplica puede responder 503 mientras otra acepta | Medir la profundidad en el broker compartido; depende del punto 1 |
| 3 | **Vistas JSF `@ViewScoped`** | `EmpresaVista`, `ChoferVista`, `VehiculoVista`; [`web.xml`](../carga-web/src/main/webapp/WEB-INF/web.xml) sin `<distributable/>` ni `STATE_SAVING_METHOD` | El estado de la vista vive en la `HttpSession` de una réplica; un postback en otra produciría `ViewExpiredException` | Elegir entre sesiones pegajosas en el balanceador o `STATE_SAVING_METHOD=client` |
| 4 | **Tareas `@Schedule` se ejecutan N veces** | [`AgendaPesajesBean.java`](../carga-ejb/src/main/java/uy/edu/fing/tse/carga/ejb/servicio/AgendaPesajesBean.java) (cada 15 min) y [`AgendaDeteccionBean.java`](../carga-ejb/src/main/java/uy/edu/fing/tse/carga/ejb/servicio/AgendaDeteccionBean.java) (cada 5 min), no persistentes | Los datos no se duplican (`ON CONFLICT`), pero se multiplica por N la carga sobre el nodo Balanzas y la base | Corto plazo: `PESAJES_AGENDA_ACTIVA=false` y `FISCALIZACION_AGENDA_ACTIVA=false` en todas las réplicas menos una (ya existen). Largo plazo: bloqueo de líder (`pg_advisory_lock`) |
| 5 | **Carrera al crear el administrador inicial** | [`InicializadorAdmin.java`](../carga-ejb/src/main/java/uy/edu/fing/tse/carga/ejb/arranque/InicializadorAdmin.java) cuenta (`contar() > 0`) y después inserta; `nombre_usuario` es `UNIQUE` | Con la base vacía y dos réplicas arrancando a la vez, una viola la restricción durante el arranque y su despliegue probablemente falla | Inserción idempotente (`ON CONFLICT DO NOTHING`) o tolerar la violación. Requiere prueba primero |
| 6 | **Puertos fijos y monitoreo de un solo destino** | `docker-compose.yml` publica `8080:8080` y `9990:9990`; Prometheus apunta solo a `central:8080` | `--scale central=N` choca de puertos y Prometheus vería una sola réplica | Quitar los puertos publicados del central, exponer solo el balanceador y usar descubrimiento por DNS en Prometheus |
| 7 | **Balanceo hacia el central** | [`carga-front/nginx.conf`](../carga-front/nginx.conf) usa el DNS de Docker; `nodo-tracking` y el generador apuntan a `http://central:8080` | Sin chequeos de salud ni afinidad; el `HttpClient` de Java cachea DNS y el reparto puede quedar desparejo (inferido) | Balanceador explícito (nginx `upstream` o el de la plataforma) con health check |
| 8 | **Retorno de ID Uruguay** | Filtro `raiz-callback-gubuy` en `configure.cli` | Asume redirección a la raíz del central directo (`localhost:8080`) | Revisar la URL de retorno para que pase por el balanceador |

## Puntos a revisar con infraestructura

- **Conexiones a PostgreSQL:** el pool es `max-pool-size=20` por réplica; N réplicas
  abren hasta N × 20. Confirmar `max_connections` del entorno.
- **Mismo `JWT_SECRET` y misma configuración** en todas las réplicas.
- **Circuit breakers** de ORS, IDE, PDI y Balanzas: el estado es por réplica.
  Es aceptable, pero cada réplica abre su circuito por su cuenta.
- **Métricas** son por instancia; los tableros deben sumar réplicas.
- `informe-performance.md` también sugiere **separar la ingesta de tracking** del
  resto del central. Conviene decidirlo en el mismo ADR.
- Riesgo menor: sin `@Version`, el contador `intentosFallidos` puede perder
  actualizaciones en logins concurrentes (inferido).

## Qué necesitamos del compañero

- [ ] Confirmar responsable del despliegue y del ADR de escalado.
- [ ] Decidir el broker compartido (punto 1) y su almacenamiento persistente;
      acordarlo con P4 porque modifica ADR-0008.
- [ ] Elegir la estrategia para JSF (punto 3): sesiones pegajosas o estado en cliente.
- [ ] Definir qué réplica ejecuta las agendas (punto 4).
- [ ] Preparar el balanceador con health check y quitar los puertos fijos (puntos 6 y 7).
- [ ] Ajustar Prometheus para descubrir todas las réplicas.
- [ ] Validar `max_connections` frente a N × 20 conexiones.
- [ ] Revisar la URL de retorno de ID Uruguay detrás del balanceador (punto 8).
- [ ] Probar con al menos dos réplicas: arranque simultáneo con base vacía, login,
      ABM JSF, ingesta de tracking bajo carga, saturación (503) y caída de una réplica
      sin pérdida de mensajes.

## Cambios de código que quedarían de nuestro lado

Una vez acordado el ADR, se pueden preparar con prueba primero:

- Alta idempotente del administrador inicial (punto 5).
- Configuración de conexión al broker externo y monitor de saturación (puntos 1 y 2).
- Ajuste de `web.xml` si se elige guardar el estado JSF en el cliente (punto 3).

## Respuesta esperada

Confirmar responsable, decisiones de los puntos 1, 3 y 4, entorno de pruebas con
varias réplicas y pasos de despliegue y recuperación. Con ese acuerdo se puede
redactar el ADR y avanzar con los cambios de código coordinados.
