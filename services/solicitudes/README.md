# Servicio de solicitudes

Servicio Spring Boot 4.2 (Java 21) de CrediYa que cubre el ciclo de vida de una solicitud de crédito:
simulación pública, radicación por el cliente, resolución por el analista y emisión de tokens de la
demostración (login). Publica eventos de dominio en RabbitMQ.

Escrito para quien viene de NestJS y React: los comentarios del código indican el equivalente en NestJS cuando ayuda.

## Qué hace

| Capacidad | Detalle |
|---|---|
| Simulación pública | Calcula la cuota con amortización francesa y la tasa vigente. Límite de peticiones por IP con Redis. |
| Radicación | Un cliente presenta una solicitud (monto 1.000.000 a 50.000.000 COP, plazo 6 a 60 meses). Queda `PENDIENTE`. |
| Resolución | Un analista aprueba (solo si la cuota es como máximo el 30 % de los ingresos) o rechaza (con motivo). |
| Eventos | `solicitud.aprobada` y `solicitud.rechazada` se publican en el exchange `crediya.eventos` con el patrón de bandeja de salida transaccional ("transactional outbox"). |
| Login de la demo | `POST /api/auth/login` emite un JWT HS256 de 2 horas. En producción lo reemplazaría Keycloak o Microsoft Entra ID (RS256 con JWKS). |

## Mapa de paquetes (arquitectura hexagonal)

Paquete base `co.crediya.solicitudes`. La regla de dependencias es `infrastructure -> application -> domain`,
verificada por ArchUnit (`ArquitecturaTest`).

```
domain/                      Java puro (sin Spring, JPA ni Jackson)
  Dinero, TasaInteres, PlazoMeses, ClienteId, SolicitudId    objetos de valor (records que validan al construirse)
  CalculadoraCuota, PoliticaCredito, Simulacion              fórmula francesa y reglas de la política de crédito
  Solicitud, EstadoSolicitud                                 agregado raíz y sus estados
  EventoSolicitud, SolicitudAprobada, SolicitudRechazada     eventos de dominio (interfaz sellada)
  CrediYaException y subclases, CodigoError                  errores de negocio con su código
application/
  port/in/                   casos de uso que ofrece la aplicación (interfaces)
  port/out/                  lo que la aplicación necesita del exterior: repositorio, tasa vigente, publicador de eventos
  usecase/                   implementaciones (clases planas; solo usan @Transactional)
infrastructure/
  adapter/in/web/            controladores REST, requests/responses, ApiExceptionHandler, límite de simulaciones
  adapter/in/web/auth/       login de la demo (usuarios, emisor de tokens)
  adapter/out/persistence/   entidades JPA, repositorios Spring Data, mapeadores, adaptador del puerto
  adapter/out/messaging/     bandeja de salida (outbox), relay hacia RabbitMQ, exchange
  adapter/out/cache/         tasa vigente con caché de Redis
  config/                    cableado de casos de uso, seguridad, JWT, caché, web
```

Equivalencias con NestJS: `@Bean` en `UseCaseConfig` ~ `providers` de un módulo; `@RestControllerAdvice` ~ filtro de
excepciones global; `SecurityConfig` ~ guards globales; `@ConfigurationProperties` ~ `ConfigService` validado;
Flyway ~ migraciones de TypeORM.

## Cómo ejecutarlo en local

Requisitos: Java 21 y la infraestructura de `docker-compose.yml` levantada (PostgreSQL en 127.0.0.1:5440, Redis y RabbitMQ):

```bash
# desde la raíz del repositorio
docker compose up -d --wait

# desde services/solicitudes
export JWT_SECRET="$(openssl rand -hex 32)"      # o cree el archivo .env en la raíz (ver .env.example)
./mvnw spring-boot:run
```

El servicio escucha en el puerto 8081. `JWT_SECRET` es obligatorio (mínimo 32 caracteres): sin él el servicio no arranca.
Las demás variables tienen valores por defecto que coinciden con el compose (ver `application.yml` y `.env.example`).

Verificación rápida:

```bash
curl "http://localhost:8081/api/simulaciones?monto=10000000&plazo=12"
curl http://localhost:8081/actuator/health/readiness
```

Usuarios de la demostración:

| Usuario | Clave | Rol | clienteId |
|---|---|---|---|
| cliente1 | cliente123 | CLIENTE | CLI-001 |
| cliente2 | cliente123 | CLIENTE | CLI-002 |
| iassoftware | iassoftware123 | CLIENTE | CLI-003 |
| keppri | keppri123 | CLIENTE | CLI-004 |
| analista1 | analista123 | ANALISTA | (ninguno) |

## Cómo probarlo

```bash
./mvnw -B test      # pruebas unitarias: dominio, casos de uso (Mockito), capa web (MockMvc) y ArchUnit
./mvnw -B verify    # además las pruebas de integración *IT (Testcontainers; requiere Docker en ejecución)
```

Las pruebas de integración levantan PostgreSQL 17, Redis 7.4 y RabbitMQ 4 en contenedores propios y efímeros
(no tocan los del compose). Cubren migraciones, login -> radicar -> aprobar por HTTP, el evento llegando a una
cola de prueba con el `message_id` correcto, el caché de Redis y el límite de peticiones (429).

## Endpoints

| Método y ruta | Acceso | Descripción |
|---|---|---|
| `POST /api/auth/login` | público | `{usuario, clave}` -> `{token, usuario, nombre, rol, clienteId}` |
| `GET /api/simulaciones?monto=&plazo=` | público, límite por IP | `{monto, plazoMeses, tasaEfectivaAnual, tasaMensual, cuotaMensual, totalAPagar}` |
| `POST /api/solicitudes` | CLIENTE | `{monto, plazoMeses, ingresosMensuales}` -> 201 con la solicitud |
| `GET /api/solicitudes/mias` | CLIENTE | solicitudes del cliente, la más reciente primero |
| `GET /api/solicitudes?estado=PENDIENTE` | ANALISTA | por estado (por defecto `PENDIENTE`), la más antigua primero |
| `POST /api/solicitudes/{id}/aprobacion` | ANALISTA | aprueba |
| `POST /api/solicitudes/{id}/rechazo` | ANALISTA | `{motivo}` rechaza |
| `GET /actuator/health/liveness`, `/readiness`, `/actuator/info` | público | sondas de Kubernetes |

Todos los montos son números JSON con 2 decimales; las tasas son porcentajes (`24.50` = 24,50 % E.A.; la mensual
tiene 4 decimales); las fechas son instantes ISO-8601 en UTC. Las peticiones autenticadas llevan
`Authorization: Bearer <token>`.

## Códigos de error

Cuerpo: `{"codigo": "...", "mensaje": "...", "detalles": ["..."]}`.

| HTTP | Código | Cuándo |
|---|---|---|
| 400 | `DATOS_INVALIDOS` | Dirección rechazada por el cortafuegos (`;`, `..` codificado); JSON mal formado, campo faltante, no numérico, no positivo o con más de 2 decimales; en el login, usuario de más de 50 o clave de más de 72 caracteres |
| 401 | `NO_AUTENTICADO` | falta el token o no es válido: vencido, mal firmado, sin `exp`, o de un CLIENTE sin `clienteId` o con un `clienteId` de más de 20 caracteres (el largo de la columna `cliente_id`). También cualquier ruta que ninguna regla de seguridad permite (ver abajo) |
| 401 | `CREDENCIALES_INVALIDAS` | usuario o clave incorrectos en el login, incluida una clave de hasta 72 caracteres que supera los 72 bytes de BCrypt (por ejemplo 72 "ñ") |
| 403 | `ACCESO_DENEGADO` | token válido pero sin el rol requerido (o sin el claim `roles`). También cualquier ruta que ninguna regla de seguridad permite (ver abajo) |
| 404 | `SOLICITUD_NO_ENCONTRADA` | la solicitud no existe |
| 404 | `RECURSO_NO_ENCONTRADO` | ruta que seguridad admite pero que ningún controlador atiende. Hoy ninguna ruta de este servicio la produce, porque seguridad rechaza antes las rutas desconocidas (ver abajo) |
| 405 | `METODO_NO_PERMITIDO` | método HTTP no permitido en una ruta que existe y que el rol de la petición sí puede usar (por ejemplo `GET /api/auth/login`, o `DELETE /api/solicitudes/mias` de un CLIENTE), con encabezado `Allow` |
| 406 | `TIPO_DE_RESPUESTA_NO_SOPORTADO` | el encabezado `Accept` solo admite formatos que la API no produce (por ejemplo `application/xml`); la API responde `application/json` |
| 409 | `ESTADO_INVALIDO` | la solicitud ya fue aprobada o rechazada |
| 409 | `CONFLICTO_CONCURRENCIA` | otra operación modificó la solicitud al mismo tiempo (bloqueo optimista) |
| 415 | `TIPO_DE_CONTENIDO_NO_SOPORTADO` | el cuerpo no es `application/json` |
| 422 | `MONTO_FUERA_DE_RANGO` | monto fuera de 1.000.000 a 50.000.000 COP |
| 422 | `PLAZO_FUERA_DE_RANGO` | plazo fuera de 6 a 60 meses |
| 422 | `CAPACIDAD_DE_PAGO_INSUFICIENTE` | la cuota supera el 30 % de los ingresos mensuales |
| 429 | `LIMITE_EXCEDIDO` | demasiadas simulaciones por minuto desde la misma IP (cabecera `Retry-After`) |
| 500 | `ERROR_INTERNO` | error inesperado (sin trazas de pila) |

### Qué responde una ruta que no existe

`SecurityConfig` deniega por defecto: las reglas listan solo las rutas del contrato y la última es `denyAll()`. No hay una
regla general para `/api/solicitudes/**`, por dos motivos: una regla con método (`GET /api/solicitudes`) no cubre `HEAD`,
que Spring MVC atiende con el método del GET, y una regla general abriría en silencio cualquier endpoint futuro a ambos
roles. Por eso el resultado depende de la ruta y del rol, y casi nunca es 404:

| Petición | Respuesta |
|---|---|
| Ruta inexistente bajo `/api/solicitudes` (por ejemplo `/api/solicitudes/no/existe`), sin token | 401 `NO_AUTENTICADO` |
| Ruta inexistente bajo `/api/solicitudes`, con token de CLIENTE o ANALISTA | 403 `ACCESO_DENEGADO` |
| Cualquier otra ruta que ninguna regla permite (por ejemplo `/api/otra-cosa`), sin token | 401 `NO_AUTENTICADO` |
| Cualquier otra ruta que ninguna regla permite, con cualquier token válido | 403 `ACCESO_DENEGADO` |
| Método sin regla sobre `/api/solicitudes` (`PUT`, `PATCH`, `DELETE`, `HEAD`), sin token | 401 `NO_AUTENTICADO` |
| Método sin regla sobre `/api/solicitudes` (`PUT`, `PATCH`, `DELETE`, `HEAD`), con cualquier token válido, incluido `HEAD` de un CLIENTE | 403 `ACCESO_DENEGADO` |
| Método incorrecto en una ruta pública (`/api/auth/login`, `/api/simulaciones`) | 405 `METODO_NO_PERMITIDO` |
| Método incorrecto en `/api/solicitudes/mias` con token de CLIENTE, o en `/api/solicitudes/{id}/aprobacion` o `/rechazo` con token de ANALISTA | 405 `METODO_NO_PERMITIDO` |
| Cualquier método en `/api/solicitudes/mias`, `/aprobacion` o `/rechazo` con el otro rol | 403 `ACCESO_DENEGADO` |
| Dirección que rechaza el cortafuegos de Spring Security (por ejemplo `/api/solicitudes;x=1`), con o sin token | 400 `DATOS_INVALIDOS` |

El 405 exige que el rol de la petición esté permitido en esa ruta: seguridad decide primero y solo deja llegar a Spring
MVC a quien puede usarla. Un endpoint nuevo necesita su propia regla en `SecurityConfig`, con su rol y, si comparte ruta
con otro endpoint, su método.

**Direcciones rechazadas por el cortafuegos.** `StrictHttpFirewall` rechaza direcciones con `;`, con `..` codificado y
similares. El manejador por defecto llama a `sendError(400)`, y el contenedor abre entonces un segundo despacho interno hacia
`/error` que el filtro del token se salta: la petición llegaría anónima a `denyAll()` y respondería 401 incluso con un
token válido. Por eso `ManejadoresSeguridad` también implementa `RequestRejectedHandler` y escribe el 400 con el cuerpo de
CrediYa directamente, sin `sendError`. La prueba `DireccionRechazadaHttpIT` lo comprueba con el servidor real (MockMvc no
hace ese segundo despacho y no puede reproducirlo). Limitación conocida: una dirección con `%2F` la rechaza el conector de
Tomcat con un 400 en HTML antes de que Spring intervenga.

## Eventos publicados

Exchange `crediya.eventos` (topic, durable); clave de enrutamiento = `tipo`; `message_id` AMQP = `eventoId`; contenido `application/json`.

```json
{"eventoId": "uuid", "tipo": "solicitud.aprobada", "ocurridoEn": "2026-12-17T10:00:00Z",
 "datos": {"solicitudId": "uuid", "clienteId": "CLI-001", "monto": 10000000.00, "plazoMeses": 12,
           "tasaEfectivaAnual": 24.50, "cuotaMensual": 936496.68}}
```

`solicitud.rechazada` lleva en `datos`: `solicitudId`, `clienteId`, `motivo`.

Entrega "al menos una vez": el evento se guarda en `outbox_eventos` dentro de la misma transacción que la solicitud, y
un relay (cada segundo, `SELECT ... FOR UPDATE SKIP LOCKED`) lo publica con confirmación del broker. Un evento puede llegar
repetido, por lo que los consumidores deben ser idempotentes (deduplicar por `eventoId`).

### Reintentos y limpieza de la bandeja de salida

Si un evento no se puede publicar (ninguna cola enlazada todavía, rechazo del broker o falta de confirmación a tiempo), la
fila queda pendiente, suma un intento (`intentos`) y espera `min(2^intentos, 60)` segundos (`proximo_intento`): 2, 4, 8... hasta
un minuto. El relay solo lee las filas cuyo `proximo_intento` ya llegó, así que un grupo de eventos sin destino no impide
publicar los más nuevos. El registro avisa en el primer fallo y luego cada 10 intentos. Si el broker no responde, el ciclo
se detiene y el siguiente lo reintenta.

Cada hora se borran las filas ya publicadas hace más de 7 días (`crediya.outbox.retencion`). Las pendientes nunca se borran.

## Configuración

Ver `src/main/resources/application.yml` (comentado) y el `.env.example` de la raíz del repositorio. Las variables se
dividen en dos grupos:

**Compartidas por todos los servicios.** Pueden ir en el archivo `.env` de la raíz (ignorado por Git), que cada servicio
importa al arrancar:

| Variable | Para qué |
|---|---|
| `JWT_SECRET` | secreto HS256 (mínimo 32 caracteres); obligatoria, sin valor por defecto |
| `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASSWORD` | servidor PostgreSQL (por defecto `localhost`, `5440`, `crediya`) |
| `REDIS_HOST`, `REDIS_PORT` | Redis |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | RabbitMQ |

**Propias de cada servicio.** Nunca van en el `.env` compartido, porque todos los servicios lo leen y se pisarían entre
sí. Se definen en el entorno de cada proceso o contenedor, o se dejan con el valor por defecto de `application.yml`:

| Variable | Valor por defecto aquí | Para qué |
|---|---|---|
| `DB_NAME` | `solicitudes_db` | base de datos de este servicio |
| `SERVER_PORT` | `8081` | puerto HTTP |
| `SIMULACION_LIMITE_POR_MINUTO` | `30` | simulaciones por minuto y por IP; `0` desactiva el límite |

Los hilos virtuales de Java 21 están activados (`spring.threads.virtual.enabled`).
