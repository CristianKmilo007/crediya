# Servicio de cartera

Microservicio de CrediYa (Spring Boot 4.2, Java 21) que administra los **créditos desembolsados**: crea el crédito y su
calendario de cuotas cuando una solicitud es aprobada, permite al cliente consultar sus créditos, pagar cuotas y ver
su historial de movimientos.

## Qué hace

- Escucha el evento `solicitud.aprobada` (RabbitMQ) y crea el crédito con su calendario de amortización francés
  (cuota fija; la última cuota absorbe el redondeo). Es idempotente: el mismo evento o la misma solicitud no crean dos créditos.
- Publica `credito.desembolsado` y `pago.aplicado` mediante una bandeja de salida transaccional (*outbox*).
- Expone una API REST para el rol `CLIENTE`; la identidad del cliente sale siempre del token (`clienteId`).
- Los pagos exigen el encabezado `Idempotency-Key`; Redis evita duplicados (si Redis cae, el servicio sigue funcionando).
  La llave se guarda por cliente, con el nombre `idem:pago:<clienteId>:<Idempotency-Key>` (`SET NX`, vigencia de 24 horas):
  dos clientes pueden usar el mismo texto sin estorbarse, y un cliente no puede saber qué llaves usan los demás.

## Mapa de paquetes (`co.crediya.cartera`)

| Paquete | Contenido |
|---|---|
| `domain` | Java puro: `Credito` (agregado), `Cuota`, `Movimiento`, `Dinero`, `TasaInteres`, eventos y excepciones |
| `application.port.in` | Casos de uso (interfaces): desembolsar, listar mis créditos, obtener, listar movimientos, pagar cuota |
| `application.port.out` | Puertos de salida: repositorio, consulta de movimientos, publicador de eventos, eventos procesados, idempotencia de pagos |
| `application.usecase` | Implementaciones (clases simples registradas con `@Bean`; solo `@Transactional`) |
| `infrastructure.adapter.in.web` | Controlador REST, respuestas y manejador de errores |
| `infrastructure.adapter.in.messaging` | Oyente de `solicitud.aprobada` |
| `infrastructure.adapter.out.persistence` | Entidades JPA, repositorios y mapeadores |
| `infrastructure.adapter.out.messaging` | Escritor de la bandeja de salida, relay y limpieza |
| `infrastructure.adapter.out.cache` | Idempotencia de pagos en Redis |
| `infrastructure.config` | Seguridad (JWT), RabbitMQ y cableado de casos de uso |

La regla de dependencias `infrastructure → application → domain` la verifican las pruebas ArchUnit.

## Ejecutar y probar

Requisitos: Java 21 y la infraestructura local (`docker compose up -d` desde la raíz: PostgreSQL 5440, Redis, RabbitMQ).

```bash
cd services/cartera
./mvnw -B test      # pruebas unitarias y de capa web (no necesitan Docker)
./mvnw -B verify    # además, las pruebas de integración *IT con Testcontainers (necesitan Docker)
./mvnw spring-boot:run
```

`JWT_SECRET` (mínimo 32 caracteres, el mismo que usa solicitudes) es obligatorio: el servicio no arranca sin él.

### Variables de entorno

Referencia: el archivo `.env.example` de la raíz del repositorio. El servicio importa el `.env` de la raíz si existe.

Compartidas (pueden ir en el `.env` de la raíz, porque todos los servicios las leen):

| Variable | Por defecto | Uso |
|---|---|---|
| `JWT_SECRET` | sin valor | Secreto HS256 de los tokens (obligatorio) |
| `DB_HOST`, `DB_PORT` | `localhost`, `5440` | PostgreSQL |
| `DB_USER`, `DB_PASSWORD` | `crediya` | Credenciales de PostgreSQL |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Redis |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | `localhost`, `5672`, `crediya`, `crediya` | RabbitMQ |

Propias de cada servicio (nunca van en el `.env` compartido; los contenedores las definen en su entorno):

| Variable | Por defecto | Uso |
|---|---|---|
| `DB_NAME` | `cartera_db` | Base de datos de cartera |
| `SERVER_PORT` | `8082` | Puerto HTTP |
| `CARTERA_REINTENTO_INICIAL` | `1s` | Espera antes del primer reintento del oyente de `solicitud.aprobada` (luego se duplica). Es de cartera: no empieza con `RABBITMQ_` porque ese prefijo es de la infraestructura compartida del `.env` de la raíz, y esta variable nunca va allí |

## Endpoints (rol `CLIENTE`)

| Método y ruta | Descripción |
|---|---|
| `GET /api/creditos` | Mis créditos, el más reciente primero |
| `GET /api/creditos/{id}` | Un crédito propio con su calendario |
| `GET /api/creditos/{id}/movimientos?antesDe=&limite=20` | Historial paginado por cursor (`limite` de 1 a 100) |
| `POST /api/creditos/{id}/cuotas/{numero}/pago` | Paga una cuota; encabezado `Idempotency-Key` obligatorio (hasta 100 caracteres) |

Sondas de Actuator: `/actuator/health/liveness` y `/actuator/health/readiness` (públicas).

### Formas de respuesta

Los montos son números JSON con 2 decimales, las fechas de vencimiento son fechas ISO y los instantes son ISO-8601 en UTC.

`GET /api/creditos` → lista de:

```json
{"id": "uuid", "solicitudId": "uuid", "monto": 10000000.00, "saldoPendiente": 10000000.00,
 "cuotaMensual": 936496.68, "plazoMeses": 12, "cuotasPagadas": 0, "estado": "VIGENTE",
 "desembolsadoEn": "2026-12-17T10:00:00Z",
 "proximaCuota": {"numero": 1, "fechaVencimiento": "2027-01-17", "valor": 936496.68}}
```

`proximaCuota` es `null` cuando el crédito está `PAGADO`.

`GET /api/creditos/{id}`:

```json
{"id": "uuid", "solicitudId": "uuid", "monto": 10000000.00, "saldoPendiente": 10000000.00,
 "tasaEfectivaAnual": 24.50, "plazoMeses": 12, "cuotaMensual": 936496.68, "estado": "VIGENTE",
 "desembolsadoEn": "2026-12-17T10:00:00Z",
 "cuotas": [{"numero": 1, "fechaVencimiento": "2027-01-17", "valor": 936496.68, "capital": 752206.17,
             "interes": 184290.51, "estado": "PENDIENTE", "pagadaEn": null}]}
```

`GET /api/creditos/{id}/movimientos`:

```json
{"items": [{"id": "uuid", "tipo": "PAGO", "valor": 936496.68, "saldoDespues": 9000000.00,
            "numeroCuota": 1, "ocurridoEn": "2026-12-17T10:01:00Z"}],
 "siguienteCursor": "2026-12-17T10:01:00Z"}
```

`siguienteCursor` se envía como `antesDe` para pedir la página siguiente; es `null` si no hay más. Se usa paginación
por cursor (*keyset*) y no `OFFSET`, porque `OFFSET` recorre y descarta todas las filas anteriores (más lento cuanto más
profunda la página) y repite o salta filas si llegan movimientos nuevos entre páginas. Limitación conocida: dos movimientos con
exactamente el mismo instante en el límite de una página podrían omitirse; en la práctica los movimientos de un
crédito ocurren con microsegundos de diferencia.

`POST .../pago` → `{"creditoId": "uuid", "numeroCuota": 1, "valor": 936496.68, "saldoPendiente": 9000000.00, "estadoCredito": "VIGENTE", "pagadoEn": "2026-12-17T10:01:00Z"}`

## Eventos

Sobre común: `{"eventoId", "tipo", "ocurridoEn", "datos"}`; el `message_id` AMQP es el `eventoId`.

**Consume** `solicitud.aprobada` en la cola durable `cartera.solicitud-aprobada` (exchange `crediya.eventos`).
Datos: `solicitudId, clienteId, monto, plazoMeses, tasaEfectivaAnual, cuotaMensual`. La cola tiene
`x-dead-letter-exchange=crediya.eventos.dlx` y la cola de mensajes muertos `cartera.solicitud-aprobada.dlq`
(enlazada con la clave `cartera.solicitud-aprobada.dlq`). Se hacen 3 intentos con espera exponencial; luego el mensaje se rechaza
sin reencolar y queda en la DLQ. La idempotencia usa la tabla `eventos_procesados` en la misma transacción que el crédito.
Los registros de más de 30 días se borran cada hora (`crediya.eventos-procesados.retencion`); aun así, una aprobación tardía
repetida de la misma solicitud no crea otro crédito, porque `creditos.solicitud_id` es único.

Cartera valida los datos del evento como defensa propia: el plazo debe estar entre 1 y 360 meses (`Credito.PLAZO_MAXIMO_MESES`),
y el monto y la cuota mensual deben ser mayores que cero. El límite es más amplio que la regla del producto (6 a 60 meses)
a propósito: esa política es de solicitudes y puede cambiar; cartera solo garantiza que un calendario sea finito y razonable.
Un evento fuera de esos límites no crea crédito y termina en la DLQ tras los 3 intentos.

**Publica** (bandeja de salida `outbox_eventos`):

| Clave | Datos |
|---|---|
| `credito.desembolsado` | `creditoId, solicitudId, clienteId, monto` |
| `pago.aplicado` | `creditoId, clienteId, numeroCuota, valor, saldoPendiente` |

El relay lee las filas pendientes con `FOR UPDATE SKIP LOCKED`, publica con confirmaciones y `mandatory`. Un evento sin cola de
destino o rechazado suma un intento y espera `min(2^intentos, 60)` segundos, para no bloquear a los eventos nuevos. Las filas
publicadas se borran pasados 7 días.

### Qué responde una ruta que no existe

`SecurityConfig` es una lista cerrada: la última regla es `denyAll()`. Por eso el resultado depende de dónde cae la ruta,
y no siempre es 404:

| Petición | Respuesta |
|---|---|
| Ruta inexistente bajo `/api/creditos`, con token de CLIENTE | 404 `RECURSO_NO_ENCONTRADO` |
| Ruta inexistente bajo `/api/creditos`, sin token | 401 `NO_AUTENTICADO` |
| Ruta inexistente bajo `/api/creditos`, con token que no es de CLIENTE (por ejemplo ANALISTA) | 403 `ACCESO_DENEGADO` |
| Cualquier otra ruta que ninguna regla permite (por ejemplo `/api/otra-cosa`), sin token | 401 `NO_AUTENTICADO` |
| Cualquier otra ruta que ninguna regla permite, con cualquier token válido | 403 `ACCESO_DENEGADO` |
| Método incorrecto en una ruta existente bajo `/api/creditos`, con token de CLIENTE | 405 `METODO_NO_PERMITIDO` |
| Dirección que rechaza el cortafuegos de Spring Security (por ejemplo `/api/creditos;x=1`), con o sin token | 400 `DATOS_INVALIDOS` |

Las reglas de `/api/creditos` no dependen del método HTTP (ninguna es solo para `GET`), así que un método distinto
(incluido `HEAD`) recibe la misma regla de acceso y no cae en otra más amplia. Un endpoint nuevo fuera de `/api/creditos`
necesita su propia regla en `SecurityConfig`, por encima de `denyAll()`.

**Direcciones rechazadas por el cortafuegos.** `StrictHttpFirewall` rechaza direcciones con `;`, con `..` codificado y
similares. El manejador por defecto llama a `sendError(400)`, y el contenedor abre entonces un segundo despacho interno hacia
`/error` que el filtro del token se salta: la petición llegaría anónima a `denyAll()` y respondería 401 incluso con un
token válido. Por eso `ManejadoresSeguridad` también implementa `RequestRejectedHandler` y escribe el 400 con el cuerpo de
CrediYa directamente, sin `sendError`. La prueba `DireccionRechazadaHttpIT` lo comprueba con el servidor real (MockMvc no
hace ese segundo despacho y no puede reproducirlo). Limitación conocida: una dirección con `%2F` la rechaza el conector de
Tomcat con un 400 en HTML antes de que Spring intervenga.

## Códigos de error

Cuerpo: `{"codigo", "mensaje", "detalles"}`.

| Estado | Código | Cuándo |
|---|---|---|
| 400 | `DATOS_INVALIDOS` | Dirección rechazada por el cortafuegos (`;`, `..` codificado); `Idempotency-Key` ausente, en blanco o de más de 100 caracteres; `limite` fuera de 1..100; parámetros mal formados |
| 401 | `NO_AUTENTICADO` | Sin token, vencido, sin `exp`, firma inválida, `alg=none`, o rol CLIENTE sin `clienteId` o con un `clienteId` de más de 20 caracteres (el largo de la columna `cliente_id`) |
| 403 | `ACCESO_DENEGADO` | Token válido sin el rol CLIENTE (o sin `roles`) |
| 404 | `CREDITO_NO_ENCONTRADO` | El crédito no existe o es de otro cliente |
| 404 | `CUOTA_NO_ENCONTRADA` | La cuota no existe en el crédito |
| 404 | `RECURSO_NO_ENCONTRADO` | Ruta inexistente bajo `/api/creditos` con token de CLIENTE (ver la tabla anterior para las demás rutas) |
| 405 | `METODO_NO_PERMITIDO` | Método HTTP no soportado |
| 406 | `TIPO_DE_RESPUESTA_NO_SOPORTADO` | `Accept` no admite JSON |
| 409 | `PAGO_DUPLICADO` | El mismo cliente ya usó esa `Idempotency-Key` en las últimas 24 horas |
| 409 | `CUOTA_YA_PAGADA` | La cuota ya está pagada |
| 409 | `ESTADO_INVALIDO` | El crédito ya está pagado por completo |
| 409 | `CONFLICTO_CONCURRENCIA` | Otra operación modificó el crédito al mismo tiempo (bloqueo optimista) |
| 415 | `TIPO_DE_CONTENIDO_NO_SOPORTADO` | Tipo de contenido no soportado |
| 422 | `CUOTA_FUERA_DE_ORDEN` | Hay una cuota anterior sin pagar |
| 500 | `ERROR_INTERNO` | Error inesperado (sin detalles internos) |
