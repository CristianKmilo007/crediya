# Arquitectura de CrediYa

Este documento explica cómo está armado CrediYa y **por qué**. Cada afirmación
apunta a un archivo del repositorio. Para ejecutar el sistema, vea el
[`README.md`](../README.md).

## 1. Mapa de contextos

CrediYa se divide en tres **contextos delimitados** (*bounded contexts* de DDD). Cada
uno es un servicio Spring Boot, tiene su propia base de datos y su propio modelo:
la palabra "solicitud" significa algo distinto en solicitudes (un trámite con
estados) y en cartera (un identificador de origen del crédito).

| Contexto | Puerto | Base de datos | Responsabilidad |
|---|---|---|---|
| `solicitudes` | 8081 | `solicitudes_db` | Simulación pública, solicitud, aprobación o rechazo; también el login (emisor del JWT) |
| `cartera` | 8082 | `cartera_db` | Créditos desembolsados, calendario de cuotas, pagos y movimientos |
| `notificaciones` | 8083 | `notificaciones_db` | Consume eventos, guarda la notificación y envía un SMS simulado |

```mermaid
flowchart LR
    sol["solicitudes"]
    car["cartera"]
    not["notificaciones"]
    sol -->|"solicitud.aprobada"| car
    sol -->|"solicitud.aprobada, solicitud.rechazada"| not
    car -->|"credito.desembolsado, pago.aplicado"| not
```

Los servicios **solo se comunican con eventos** asíncronos por RabbitMQ; ninguno
llama a otro por HTTP. Así, si cartera está caída, aprobar una solicitud sigue
funcionando: el evento espera en la bandeja de salida (*outbox*) y en la cola.

### Eventos, exchanges y colas

- Exchange `crediya.eventos` (tipo *topic*, durable) y exchange de mensajes
  muertos `crediya.eventos.dlx` (*topic*, durable).
- Sobre del evento: `{"eventoId", "tipo", "ocurridoEn", "datos": {...}}`. El
  `message_id` de AMQP es el `eventoId`.

| Clave de enrutamiento | La publica | Datos |
|---|---|---|
| `solicitud.aprobada` | solicitudes | `solicitudId`, `clienteId`, `monto`, `plazoMeses`, `tasaEfectivaAnual`, `cuotaMensual` |
| `solicitud.rechazada` | solicitudes | `solicitudId`, `clienteId`, `motivo` |
| `credito.desembolsado` | cartera | `creditoId`, `solicitudId`, `clienteId`, `monto` |
| `pago.aplicado` | cartera | `creditoId`, `clienteId`, `numeroCuota`, `valor`, `saldoPendiente` |

| Cola | La declara | Enlaces (`crediya.eventos`) | Cola de mensajes muertos |
|---|---|---|---|
| `cartera.solicitud-aprobada` | cartera (`infrastructure/config/RabbitConfig.java`) | `solicitud.aprobada` | `cartera.solicitud-aprobada.dlq` |
| `notificaciones.eventos` | notificaciones (`infrastructure/config/RabbitConfig.java`) | `solicitud.*`, `credito.*`, `pago.*` | `notificaciones.eventos.dlq` |

`solicitud.aprobada` llega a **dos colas** a la vez (cartera y notificaciones):
es el *fan-out* que muestra la demostración. Quien publica declara solo el
exchange `crediya.eventos`; quien consume declara los dos exchanges y sus colas.
Las declaraciones son idempotentes, así que el orden de arranque de los servicios
no importa.

## 2. Vista de ejecución

```mermaid
flowchart TB
    nav["Navegador"]
    subgraph docker["Red de Docker o namespace crediya"]
        web["web: nginx sirve la SPA y reenvia /api"]
        sol["solicitudes :8081"]
        car["cartera :8082"]
        not["notificaciones :8083"]
        subgraph pgbox["PostgreSQL 17: una instancia"]
            db1[("solicitudes_db")]
            db2[("cartera_db")]
            db3[("notificaciones_db")]
        end
        rd[("Redis 7.4")]
        mq{{"RabbitMQ 4"}}
    end
    nav -->|"HTTP :8080 o :30080"| web
    web -->|"/api/auth, /api/simulaciones, /api/solicitudes"| sol
    web -->|"/api/creditos"| car
    web -->|"/api/notificaciones"| not
    sol --> db1
    car --> db2
    not --> db3
    sol --> rd
    car --> rd
    sol --> mq
    car --> mq
    mq --> car
    mq --> not
```

- **Una instancia de PostgreSQL, tres bases** (`infra/docker/postgres/init/01-crear-bases.sql`):
  cada servicio es dueño de sus datos y nadie más los consulta. Se eligió una sola
  instancia para ahorrar memoria; con
  presupuesto serían tres instancias o servicios gestionados.
- **Redis** lo usan solicitudes y cartera. notificaciones no lo usa.
- **El navegador solo conoce un origen.** `web` (nginx, `frontend/nginx/default.conf.template`)
  sirve la SPA y reenvía por prefijo: `/api/auth`, `/api/simulaciones` y
  `/api/solicitudes` a solicitudes; `/api/creditos` a cartera; `/api/notificaciones`
  a notificaciones. Cualquier otra ruta `/api/` responde 404 JSON. Sin CORS, porque
  todo es del mismo origen.
- En Compose solo `web` publica un puerto (`127.0.0.1:8080`); PostgreSQL, Redis y
  RabbitMQ publican los suyos solo en `127.0.0.1` para trabajar desde el IDE.

## 3. El flujo principal

```mermaid
sequenceDiagram
    autonumber
    actor C as Cliente
    actor A as Analista
    participant N as nginx web
    participant S as solicitudes
    participant R as Redis
    participant Q as RabbitMQ
    participant K as cartera
    participant T as notificaciones

    C->>N: POST /api/auth/login
    N->>S: usuario y clave
    S-->>C: JWT HS256 con roles, nombre y clienteId

    C->>N: GET /api/simulaciones?monto=&plazo=
    N->>S: reenvia con la IP real del cliente
    S->>R: INCR rl:simulacion:ip:minuto
    R-->>S: contador de la ventana
    S-->>C: 200 con la cuota, o 429 con Retry-After

    C->>S: POST /api/solicitudes con el JWT
    S-->>C: 201 solicitud PENDIENTE
    A->>S: POST /api/solicitudes/id/aprobacion con el JWT
    Note over S: una transaccion guarda la solicitud APROBADA y la fila del outbox
    S-->>A: 200 solicitud APROBADA

    loop cada segundo
        S->>Q: relay publica solicitud.aprobada con confirmacion
    end
    Q->>K: cola cartera.solicitud-aprobada
    Q->>T: cola notificaciones.eventos
    Note over K: una transaccion registra el eventoId, crea el credito y escribe credito.desembolsado en su outbox
    K->>Q: relay publica credito.desembolsado
    Q->>T: cola notificaciones.eventos
    Note over T: inserta la notificacion con ON CONFLICT DO NOTHING y luego envia el SMS simulado

    C->>K: POST /api/creditos/id/cuotas/1/pago con Idempotency-Key
    K->>R: SET NX idem:pago:clienteId:llave
    R-->>K: reservada
    Note over K: una transaccion marca la cuota pagada, baja el saldo y escribe pago.aplicado
    K-->>C: 200 con el saldo pendiente
    K->>Q: relay publica pago.aplicado
    Q->>T: cola notificaciones.eventos

    C->>T: GET /api/notificaciones
    T-->>C: aprobada, credito desembolsado y pago aplicado
```

Lo que conviene notar:

1. **Login.** `AuthController` valida contra un directorio de usuarios de demo y
   `EmisorTokens` firma el JWT (§6). Los otros dos servicios solo lo validan.
2. **Simulación pública.** `LimiteSimulacionInterceptor` cuenta peticiones por IP y
   minuto en Redis (§5.5). La cuota se calcula en el dominio (`CalculadoraCuota`).
3. **Aprobar** (`AprobarSolicitudService`): carga el agregado, ejecuta
   `solicitud.aprobar(...)` (regla del 30 % de los ingresos), guarda y encola el
   evento, todo en una transacción.
4. **Outbox y RabbitMQ.** `OutboxRelay` lee las filas pendientes cada segundo y
   publica con confirmación (§5.1).
5. **Cartera** (`SolicitudAprobadaListener` → `DesembolsarCreditoService`): anota el
   `eventoId` en `eventos_procesados`, crea el `Credito` con su calendario de cuotas
   y escribe el evento `credito.desembolsado` en su propio outbox.
6. **Pago.** El cliente envía una `Idempotency-Key`; `PagarCuotaService` la reserva
   en Redis y llama a `AplicarPagoService` (§5.4).
7. **Notificaciones** (`EventoListener` → `RegistrarNotificacionService`): guarda la
   notificación y solo después envía el SMS (un SMS no se puede deshacer).

## 4. Capas hexagonales (ejemplo: solicitudes)

Paquete base `co.crediya.solicitudes`; los otros dos servicios tienen la misma
forma con su propio paquete. Esta es la **arquitectura hexagonal** (puertos y
adaptadores) con paquetes que "gritan" el negocio (*screaming architecture*).

```mermaid
flowchart TB
    subgraph infra["infrastructure"]
        entrada["adapter/in/web: controladores REST y filtro de limite"]
        salida["adapter/out: persistence, messaging, cache"]
        cfg["config: UseCaseConfig, SecurityConfig, JwtConfig"]
    end
    subgraph app["application"]
        pin["port/in: casos de uso, por ejemplo AprobarSolicitudUseCase"]
        uc["usecase: AprobarSolicitudService"]
        pout["port/out: SolicitudRepositoryPort, PublicadorEventosPort, TasaVigentePort"]
    end
    subgraph dom["domain: Java puro"]
        agg["Solicitud, Dinero, PlazoMeses, TasaInteres, PoliticaCredito, eventos"]
    end
    entrada --> pin
    pin --- uc
    uc --> pout
    uc --> agg
    salida -.->|"implementa"| pout
    cfg -.->|"cablea con @Bean"| uc
```

| Paquete | Contenido real (solicitudes) | Reglas |
|---|---|---|
| `domain/` | `Solicitud` (agregado), `Dinero`, `PlazoMeses`, `TasaInteres`, `PoliticaCredito`, `CalculadoraCuota`, `Simulacion`, eventos `SolicitudAprobada` y `SolicitudRechazada`, excepciones y `CodigoError` | Java puro: ni Spring, ni JPA, ni Jackson |
| `application/port/in/` | `AprobarSolicitudUseCase`, `RadicarSolicitudUseCase`, `SimularCreditoUseCase`, ... | Lo que la aplicación ofrece |
| `application/port/out/` | `SolicitudRepositoryPort`, `PublicadorEventosPort`, `TasaVigentePort` | Lo que la aplicación necesita del exterior |
| `application/usecase/` | `AprobarSolicitudService`, ... | Clases planas, registradas con `@Bean`; la única anotación de framework es `@Transactional`; no son `final` (el *proxy* de `@Transactional` hereda de ellas) |
| `infrastructure/adapter/in/web/` | `SolicitudController`, `SimulacionController`, `ApiExceptionHandler`, `LimiteSimulacionInterceptor`, `auth/` | Validación de formato (Bean Validation) y traducción de errores |
| `infrastructure/adapter/out/persistence/` | `SolicitudEntity`, `SolicitudRepositoryAdapter`, `SolicitudPersistenceMapper` | La entidad JPA no es el agregado: un mapeador las separa |
| `infrastructure/adapter/out/messaging/` | `PublicadorEventosOutboxAdapter`, `OutboxRelay`, `RabbitConfig` | Outbox y relay |
| `infrastructure/adapter/out/cache/` | `TasaVigenteLector`, `TasaVigenteAdapter` | Caché de Redis |
| `infrastructure/config/` | `UseCaseConfig`, `SecurityConfig`, `JwtConfig`, `CacheConfig`, `WebConfig` | Cableado |

**Cómo lo hace cumplir ArchUnit.** `architecture/ArquitecturaTest.java` (uno por
servicio) corre con las pruebas unitarias y falla la construcción si alguien rompe
la regla de dependencias. Reglas de solicitudes:

- el dominio solo depende de `domain` y del JDK (`java..`);
- la aplicación solo depende de `application`, `domain`, el JDK y
  `org.springframework.transaction.annotation..` (para `@Transactional`);
- el dominio no depende de la aplicación ni de la infraestructura, y la aplicación
  no depende de la infraestructura;
- los casos de uso no llevan `@Component` ni `@Service` y no son `final`;
- los adaptadores de salida no dependen de los de entrada;
- solo la infraestructura usa `jakarta.persistence` y `org.springframework.data`.

Equivalencia con NestJS: los puertos son las interfaces de los *providers*; los
adaptadores, sus implementaciones; `UseCaseConfig` es el `providers: [...]` del
módulo; `ArquitecturaTest` no tiene equivalente directo (sería una regla de
`eslint-plugin-boundaries`).

## 5. Patrones de fiabilidad

### 5.1 *Transactional outbox* (publicar sin perder ni duplicar)

Problema: guardar en la base **y** publicar en RabbitMQ no puede ser atómico (son
dos sistemas). Si se publica y luego falla el commit, se anuncia algo que no pasó;
si se hace commit y falla la publicación, el evento se pierde.

Solución: el evento se escribe en la tabla `outbox_eventos`, **en la misma
transacción** que el agregado (`PublicadorEventosOutboxAdapter`, llamado desde el
caso de uso con `@Transactional`). Un *relay* (`OutboxRelay`, `@Scheduled` cada
~1 s) lee las filas pendientes con `SELECT ... FOR UPDATE SKIP LOCKED`
(`OutboxEventoJpaRepository`), publica con *publisher confirms* y bandera
`mandatory`, y marca la fila como publicada **solo** tras un `ack` positivo de un
mensaje enrutado. Si ninguna cola lo recibe (por ejemplo, el consumidor aún no
declaró su cola) o el broker no confirma, la fila sigue pendiente y se reintenta con
espera exponencial (máximo 60 s, columnas `intentos` y `proximo_intento`). Las
filas publicadas se limpian a los 7 días (`OutboxLimpieza`). `SKIP LOCKED` permite
varias réplicas del relay sin que se pisen.

Existe en **solicitudes** (`.../adapter/out/messaging/`) y en **cartera**
(mismo paquete). Garantía: **al menos una vez**; por eso los consumidores son
idempotentes.

### 5.2 Consumidores idempotentes

- **cartera**: `DesembolsarCreditoService` registra el `eventoId` en
  `eventos_procesados` (`EventosProcesadosAdapter`) dentro de la misma transacción
  que crea el crédito; un evento repetido devuelve `EVENTO_YA_PROCESADO`. La
  restricción única sobre `solicitud_id` bloquea además una aprobación duplicada
  tardía. Las filas de más de 30 días se purgan (`EventosProcesadosLimpieza`).
- **notificaciones**: cada evento produce como máximo una notificación;
  `notificaciones.evento_id` es único y el *insert* usa `ON CONFLICT (evento_id) DO
  NOTHING` (`NotificacionJpaRepository`). El SMS se envía solo si el *insert*
  creó la fila.

### 5.3 Reintentos y colas de mensajes muertos

En cartera y notificaciones (`application.yml`): reintento del oyente de Spring AMQP,
3 intentos en total (el primero más 2 reintentos) con espera exponencial desde 1 s
(multiplicador 2, máximo 10 s) y `default-requeue-rejected: false`. Al agotarlos, el
mensaje se rechaza **sin reencolar** y RabbitMQ lo envía, por el
`x-dead-letter-exchange` de la cola, a `<cola>.dlq` (a través de
`crediya.eventos.dlx`), donde queda para revisarlo. Un evento de **tipo
desconocido** se confirma y se ignora con un registro (para que un evento nuevo no
termine en la cola de mensajes muertos); un evento conocido con **datos
inválidos** sí va a la cola de mensajes muertos.

### 5.4 Idempotencia de pagos (Redis)

`POST /api/creditos/{id}/cuotas/{numero}/pago` exige la cabecera `Idempotency-Key`.
`PagarCuotaService` hace `SET NX` con vigencia de 24 h sobre
`idem:pago:<clienteId>:<Idempotency-Key>` (`IdempotenciaPagoRedisAdapter`): si la llave
ya existe, responde `409 PAGO_DUPLICADO`; si el pago falla, **libera** la llave para
poder reintentar. La clave incluye al cliente, así que la llave de uno nunca bloquea
ni revela el pago de otro. Defensa en profundidad: aunque Redis no estuviera, el
dominio (`Credito.aplicarPago`) rechaza pagar dos veces la misma cuota
(`CUOTA_YA_PAGADA`) o fuera de orden (`CUOTA_FUERA_DE_ORDEN`), y la columna con
`@Version` detecta pagos concurrentes (`CONFLICTO_CONCURRENCIA`). Si Redis no
responde, el adaptador deja pasar el pago con una advertencia (*fail open*), porque
las reglas del dominio ya protegen el saldo.

### 5.5 Límite de peticiones y caché (Redis)

- **Límite** (`LimiteSimulacionInterceptor`): `INCR` sobre
  `rl:simulacion:<ip>:<minuto-época>` con caducidad de la ventana; si supera
  `SIMULACION_LIMITE_POR_MINUTO` (30 por defecto; 0 lo desactiva) responde
  `429 LIMITE_EXCEDIDO` con `Retry-After`. Si Redis falla, **deja pasar** y registra
  una advertencia (*fail open*): es mejor degradar la protección que tumbar la
  simulación.
- **Caché de la tasa vigente** (`TasaVigenteLector`, `@Cacheable("tasa-vigente")`,
  vida de 1 hora): evita consultar la tabla `tasas` en cada simulación. `CacheConfig`
  hace que un fallo de Redis caiga a PostgreSQL en lugar de dar error.

## 6. Seguridad

- **JWT HS256**, firmado con `JWT_SECRET` (mínimo 32 caracteres; sin valor por
  defecto: el servicio **no arranca** si falta, `JwtProperties`). **Lo emite
  solicitudes** (`EmisorTokens`) y **lo valida cada servicio** como *OAuth2
  resource server* (`JwtConfig`, `NimbusJwtDecoder` limitado a HS256: rechaza `alg=none`
  y otros algoritmos). Claims: `sub`, `nombre`, `clienteId` (solo clientes), `roles`
  y `exp` (2 horas).
- **Roles**: `CLIENTE` y `ANALISTA`. `SecurityConfig` convierte el claim `roles` en
  autoridades `ROLE_*`.
- **Denegar por defecto**: la última regla de cada `SecurityConfig` es
  `.anyRequest().denyAll()`. Una ruta que ninguna regla admite responde 401 sin token
  y 403 con token. Cada ruta de solicitudes tiene su propia regla (comparten prefijo
  roles distintos); cartera cubre `/api/creditos/**` entera porque solo el
  `CLIENTE` la usa.
- **404 en vez de 403** para recursos ajenos: un cliente que pide el crédito de otro
  recibe `CREDITO_NO_ENCONTRADO`, para no revelar que existe.
- **Sesión sin estado** (`STATELESS`), CSRF desactivado (no hay cookies de sesión:
  el token viaja en `Authorization: Bearer`).
- **IP del cliente**: nginx (`frontend/nginx/proxy-api.inc`) **sobrescribe**
  `X-Forwarded-For` con la dirección que ve (`$remote_addr`, tras confiar solo en el
  rango configurado con `set_real_ip_from`) y borra las demás cabeceras
  `Forwarded`; los servicios usan `SERVER_FORWARD_HEADERS_STRATEGY=native`. Así
  un cliente no puede falsear su IP para esquivar el límite.
- **Producción**: un proveedor de identidad (Keycloak, Microsoft Entra ID) emitiría
  tokens RS256 publicados por JWKS, y los servicios solo validarían. Con HS256,
  cualquier servicio que conozca el secreto podría emitir tokens.

## 7. Frontend (Angular 21)

- **Sin zone.js** (*zoneless*), componentes *standalone*, **signals** para el estado
  (`SessionStore`, estado de cada pantalla) y el control de flujo nativo (`@if`,
  `@for`). Formularios reactivos tipados, solo APIs estables.
- **Carpetas** (`frontend/src/app`):

  | Carpeta | Contenido |
  |---|---|
  | `core/auth` | `SessionStore` (sesión en *signals*, persistida en `sessionStorage`), `LoginService`, guards (`rolGuard`, `soloInvitadoGuard`, `autenticadoGuard`) |
  | `core/http` | `authInterceptor`, `errorInterceptor`, `crearCargaRemota()` |
  | `core/layout` | Shell, barra lateral y migas |
  | `features/<x>/` | `data-access/` (servicios HTTP), `containers/` (inyectan servicios y guardan estado), `components/` (solo `input()` y `output()`), `models/`. Funcionalidades: `simulador`, `login`, `solicitudes`, `creditos`, `notificaciones`, `analista` |
  | `shared/components` | Los componentes **Zard UI** (copiados con `zard-cli`; atomos y algunas moléculas) |
  | `shared/ui` | Moléculas y organismos propios: `dinero.pipe`, badges de estado, `cupon` |
  | `testing` | Ayudas de prueba |

- **Contenedor y presentacional**: el contenedor orquesta y el componente
  presentacional solo recibe datos y emite eventos. Es el equivalente de separar,
  en React, el componente con *hooks* del componente de presentación.
- **Zard UI**: biblioteca de estilo shadcn/ui para Angular, sobre Tailwind 4 y
  Angular CDK. Sus archivos viven en el repositorio (se editan, no se importan de
  `node_modules`); `shared/components/README.md` lista los cambios locales.
- **Interceptors** (`provideHttpClient(withFetch(), withInterceptors([authInterceptor,
  errorInterceptor]))` en `app.config.ts`): `authInterceptor` agrega
  `Authorization: Bearer` solo a peticiones del mismo origen `/api/` y nunca al login;
  `errorInterceptor` traduce `{codigo, mensaje, detalles}` a un error tipado y, ante
  un 401 de una petición con el token vigente, cierra la sesión y envía a
  `/ingresar?returnUrl=...`.
- **Guards**: `rolGuard(ROL.CLIENTE)` y `rolGuard(ROL.ANALISTA)` protegen las rutas
  (`app.routes.ts`, todas con carga perezosa).
- **Proxy de desarrollo y nginx**: con `npm start`, `frontend/proxy.conf.mjs` reenvía
  `/api/...` a `localhost:8081`, `8082` y `8083`. En producción hace lo mismo
  nginx (`default.conf.template`) hacia los servicios por nombre. Misma tabla de rutas
  en ambos, así el navegador siempre usa rutas relativas.

## 8. Vistas de despliegue

### 8.1 Docker Compose

`docker-compose.yml`: `postgres`, `redis` y `rabbitmq` siempre; `solicitudes`,
`cartera`, `notificaciones` y `web` con el perfil `app`. Imágenes multietapa
(Maven → JRE en los servicios; Node → nginx sin privilegios en `web`), usuario sin
privilegios y memoria limitada. Detalle: [`infra/docker/README.md`](../infra/docker/README.md).

### 8.2 Kubernetes (kustomize)

```mermaid
flowchart TB
    base["infra/k8s/base: postgres, redis, rabbitmq, 3 servicios, web, HPA"]
    local["overlays/local: imagenes crediya/*:local y NodePort 30080"]
    ec2["overlays/ec2: imagenes de GHCR (publicas) y Ingress de Traefik"]
    base --> local
    base --> ec2
```

- `base`: StatefulSets con volúmenes para postgres, redis y rabbitmq; Deployments
  para los servicios y `web`, con sondas de arranque, disponibilidad y vida sobre
  Actuator, un *init container* que espera a la infraestructura, usuario sin
  privilegios y límites de recursos; un `HorizontalPodAutoscaler` para solicitudes
  (1 a 3 réplicas, CPU al 70 %). Configuración en el ConfigMap `crediya-config` y
  el Secret `crediya-secrets` (creado aparte desde `infra/k8s/secrets.env`).
- Actualización gradual (`maxUnavailable: 0`, `maxSurge: 1`).
- El overlay `ec2` se aplicó a k3s en EC2; el `local` solo se ha renderizado.
  Guía: [`infra/k8s/README.md`](../infra/k8s/README.md).

### 8.3 EC2 con k3s y Traefik

Una instancia `m7i-flex.large` con Ubuntu. `infra/ec2/bootstrap.sh` instala k3s
(con Traefik configurado para conservar la IP del cliente), el namespace y los
secretos. El overlay `ec2` agrega un Ingress de Traefik en el puerto 80 e imágenes
de GitHub Container Registry. Guía: [`docs/ec2.md`](ec2.md).

El link público, <https://w3a79yycm8.execute-api.us-east-1.amazonaws.com>, lo crea
`infra/ec2/enlace-https.yaml` (API Gateway, enlace de VPC y Cloud Map): el
visitante usa HTTPS y el enlace llega a la instancia en HTTP por la red privada.

### 8.4 Tubería de CI/CD

```mermaid
flowchart LR
    push["push o pull request"] --> ci["ci.yml: servicios, frontend, infra, e2e"]
    ci -->|"verde, push a main"| cd["cd.yml: construye y publica 4 imagenes"]
    cd --> art[("GHCR: etiqueta = SHA corto")]
    art --> dep["deploy.yml a mano: entorno ec2 con revisor"]
    dep -->|"kubectl apply por SSH"| k3s["k3s en EC2"]
```

CI valida (`mvnw verify` por servicio, `npm test` y `npm run build`, renderizado de
Kubernetes, shellcheck y la prueba de humo con Compose); CD publica las imágenes con
el SHA corto; el despliegue es manual y protegido por un entorno de GitHub. Guía:
[`docs/ci-cd.md`](ci-cd.md). Los tres flujos corren en GitHub desde el 20/12/2026.
