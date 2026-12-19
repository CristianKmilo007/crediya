# Servicio de notificaciones

Microservicio de CrediYa (Spring Boot 4.2, Java 21) que **avisa al cliente** de lo que ocurre con sus solicitudes y
créditos: escucha los eventos que publican solicitudes y cartera, guarda una notificación por cada uno, envía un SMS
(simulado) y permite al cliente consultar las suyas.

## Qué hace

- Consume cuatro eventos de dominio de RabbitMQ y crea una notificación para el `clienteId` de cada uno. El texto lo
  escribe el dominio, en español neutro y tratando al cliente de usted. Los montos usan el formato colombiano (`.` para
  los miles, `,` para los decimales, dos decimales), sin depender de la configuración regional de la JVM.
- Envía un SMS por cada notificación nueva. El envío es simulado: una línea INFO en el registro.
- Expone una única consulta REST, `GET /api/notificaciones`, para el rol `CLIENTE`; la identidad del cliente sale siempre
  del token (`clienteId`).
- No publica eventos, no usa Redis y no tiene bandeja de salida (*outbox*): solo consume y consulta.

## Mapa de paquetes (`co.crediya.notificaciones`)

| Paquete | Contenido |
|---|---|
| `domain` | Java puro: `Notificacion` (con el texto de cada tipo), `TipoNotificacion`, `ClienteId`, `Dinero` |
| `application.port.in` | Casos de uso (interfaces): registrar una notificación, listar las mías |
| `application.port.out` | Puertos de salida: repositorio de notificaciones y `EnviadorSms` |
| `application.usecase` | Implementaciones (clases simples registradas con `@Bean`, sin anotaciones de Spring) |
| `infrastructure.adapter.in.web` | Controlador REST, respuesta y manejador de errores |
| `infrastructure.adapter.in.messaging` | Oyente de la cola `notificaciones.eventos` |
| `infrastructure.adapter.out.persistence` | Entidad JPA, repositorio y mapeador |
| `infrastructure.adapter.out.sms` | Adaptador que simula el envío del SMS |
| `infrastructure.config` | Seguridad (JWT), RabbitMQ y cableado de casos de uso |

La regla de dependencias `infrastructure → application → domain` la verifican las pruebas ArchUnit.

## Ejecutar y probar

Requisitos: Java 21 y la infraestructura local (`docker compose up -d` desde la raíz: PostgreSQL 5440, RabbitMQ).

```bash
cd services/notificaciones
./mvnw -B test      # pruebas unitarias, de capa web y de arquitectura (no necesitan Docker)
./mvnw -B verify    # además, las pruebas de integración *IT con Testcontainers (necesitan Docker)
./mvnw spring-boot:run
```

`JWT_SECRET` (mínimo 32 caracteres, el mismo que usa solicitudes) es obligatorio: el servicio no arranca sin él. Las
pruebas usan un secreto propio que define el `pom.xml` para Surefire y Failsafe.

Las pruebas de integración (`*IT`) arrancan PostgreSQL y RabbitMQ reales con Testcontainers y comparten un solo contexto
de Spring (`IntegracionBase`). Cubren: una notificación por cada tipo de evento, la entrega repetida, los 3 intentos y la
cola de mensajes muertos, el tipo desconocido, el SMS después del *commit*, la consulta HTTP (solo las del cliente, la
más reciente primero, máximo 100) y las direcciones que rechaza el cortafuegos de Spring Security.

### Variables de entorno

Referencia: el archivo `.env.example` de la raíz del repositorio. El servicio importa el `.env` de la raíz si existe.

Compartidas (pueden ir en el `.env` de la raíz, porque todos los servicios las leen):

| Variable | Por defecto | Uso |
|---|---|---|
| `JWT_SECRET` | sin valor | Secreto HS256 de los tokens (obligatorio) |
| `DB_HOST`, `DB_PORT` | `localhost`, `5440` | PostgreSQL |
| `DB_USER`, `DB_PASSWORD` | `crediya` | Credenciales de PostgreSQL |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | `localhost`, `5672`, `crediya`, `crediya` | RabbitMQ |

Propias de cada servicio (nunca van en el `.env` compartido; los contenedores las definen en su entorno):

| Variable | Por defecto | Uso |
|---|---|---|
| `DB_NAME` | `notificaciones_db` | Base de datos de notificaciones |
| `SERVER_PORT` | `8083` | Puerto HTTP |
| `NOTIFICACIONES_REINTENTO_INICIAL` | `1s` | Espera antes del primer reintento del oyente (luego se duplica). Es de notificaciones: no empieza con `RABBITMQ_` porque ese prefijo es de la infraestructura compartida del `.env` de la raíz, y esta variable nunca va allí |

## Endpoint (rol `CLIENTE`)

| Método y ruta | Descripción |
|---|---|
| `GET /api/notificaciones` | Mis 100 notificaciones más recientes, la más reciente primero |

Sondas de Actuator: `/actuator/health/liveness` y `/actuator/health/readiness` (públicas), además de `/actuator/info`.

`GET /api/notificaciones` no recibe parámetros: el cliente es el del token. Responde una lista de:

```json
{"id": "uuid", "tipo": "SOLICITUD_APROBADA",
 "mensaje": "Su solicitud de crédito por $10.000.000,00 fue aprobada. Cuota mensual: $512.345,67.",
 "ocurridoEn": "2026-12-17T10:00:00Z"}
```

- `tipo` es `SOLICITUD_APROBADA`, `SOLICITUD_RECHAZADA`, `CREDITO_DESEMBOLSADO` o `PAGO_APLICADO`.
- `ocurridoEn` es el instante del hecho (el del evento), no el de su procesamiento, en ISO-8601 UTC. La lista se ordena por
  ese campo, de la más reciente a la más antigua, así que un evento que llega tarde ocupa su lugar cronológico.
- La respuesta no incluye el `clienteId` ni el `eventoId`.

Textos de cada tipo (el cliente recibe exactamente el mismo mensaje en la API y en el SMS):

| Tipo | Ejemplo |
|---|---|
| `SOLICITUD_APROBADA` | Su solicitud de crédito por $10.000.000,00 fue aprobada. Cuota mensual: $512.345,67. |
| `SOLICITUD_RECHAZADA` | Su solicitud de crédito fue rechazada. Motivo: Ingresos insuficientes |
| `CREDITO_DESEMBOLSADO` | Su crédito por $10.000.000,00 fue desembolsado. |
| `PAGO_APLICADO` | Recibimos su pago de la cuota 3 por $936.496,68. Saldo pendiente: $6.000.000,00. |

La columna `mensaje` mide 600 caracteres: el motivo de un rechazo admite hasta 500 (el límite de solicitudes) más unos 50 de
texto fijo.

### Qué responde una ruta que no existe

`SecurityConfig` es una lista cerrada: la última regla es `denyAll()`. Por eso el resultado depende de dónde cae la ruta,
y no siempre es 404. La única ruta de la API tiene una regla propia (la ruta exacta, sin prefijo y sin método): no hay
regla `/api/notificaciones/**`, así que una ruta futura nunca queda abierta a CLIENTE por olvido.

| Petición | Respuesta |
|---|---|
| `GET /api/notificaciones` sin token | 401 `NO_AUTENTICADO` |
| `GET` o `HEAD /api/notificaciones` con token que no es de CLIENTE (por ejemplo ANALISTA) | 403 `ACCESO_DENEGADO` |
| Método incorrecto (`POST`, `PUT`, `PATCH`, `DELETE`) en `/api/notificaciones`, con token de CLIENTE | 405 `METODO_NO_PERMITIDO` |
| Cualquier otra ruta, incluso bajo el prefijo (`/api/notificaciones/123`, `/api/notificaciones/`) o `/api/otra-cosa`, sin token | 401 `NO_AUTENTICADO` |
| Cualquier otra ruta, con cualquier token válido | 403 `ACCESO_DENEGADO` |
| Dirección que rechaza el cortafuegos de Spring Security (por ejemplo `/api/notificaciones;x=1`), con o sin token | 400 `DATOS_INVALIDOS` |

La regla no depende del método HTTP (no es solo para `GET`): una regla solo para `GET` no cubre `HEAD`, que Spring MVC
atiende con el manejador de `GET`, y ese método caería en otra regla. Un endpoint nuevo necesita su propia regla en
`SecurityConfig`, por encima de `denyAll()`.

**Direcciones rechazadas por el cortafuegos.** `StrictHttpFirewall` rechaza direcciones con `;`, con `..` codificado y
similares. El manejador por defecto llama a `sendError(400)`, y el contenedor abre entonces un segundo despacho interno hacia
`/error` que el filtro del token se salta: la petición llegaría anónima a `denyAll()` y respondería 401 incluso con un
token válido. Por eso `ManejadoresSeguridad` también implementa `RequestRejectedHandler` y escribe el 400 con el cuerpo de
CrediYa directamente, sin `sendError`. La prueba `ApiHttpIT` lo comprueba con el servidor real (MockMvc no hace ese segundo
despacho y no puede reproducirlo). Limitación conocida: una dirección con `%2F` la rechaza el conector de Tomcat con un 400 en
HTML antes de que Spring intervenga.

## Códigos de error

Cuerpo: `{"codigo", "mensaje", "detalles"}`.

| Estado | Código | Cuándo |
|---|---|---|
| 400 | `DATOS_INVALIDOS` | Dirección rechazada por el cortafuegos (`;`, `..` codificado); parámetros mal formados |
| 401 | `NO_AUTENTICADO` | Sin token, vencido, sin `exp`, firma inválida, `alg=none`, o rol CLIENTE sin `clienteId` o con un `clienteId` de más de 20 caracteres (el largo de la columna `cliente_id`) |
| 403 | `ACCESO_DENEGADO` | Token válido sin el rol CLIENTE (o sin `roles`), o una ruta que ninguna regla permite |
| 405 | `METODO_NO_PERMITIDO` | Método HTTP no soportado en `/api/notificaciones` |
| 406 | `TIPO_DE_RESPUESTA_NO_SOPORTADO` | `Accept` no admite JSON |
| 500 | `ERROR_INTERNO` | Error inesperado (sin detalles internos) |

Este servicio no tiene errores de negocio (409, 422) ni rutas con parámetros que generen 404: `RECURSO_NO_ENCONTRADO` solo
existe en el manejador por si Spring MVC lo produjera, pero ninguna regla de seguridad deja llegar una ruta desconocida.

## Eventos

Sobre común: `{"eventoId", "tipo", "ocurridoEn", "datos"}`; el `message_id` AMQP es el `eventoId`.

**Consume** en la cola durable `notificaciones.eventos`, enlazada al exchange `crediya.eventos` con las claves
`solicitud.*`, `credito.*` y `pago.*`:

| Clave | Publica | Datos obligatorios | Tipo de notificación |
|---|---|---|---|
| `solicitud.aprobada` | solicitudes | `solicitudId, clienteId, monto, plazoMeses, tasaEfectivaAnual, cuotaMensual` | `SOLICITUD_APROBADA` |
| `solicitud.rechazada` | solicitudes | `solicitudId, clienteId, motivo` (máximo 500 caracteres) | `SOLICITUD_RECHAZADA` |
| `credito.desembolsado` | cartera | `creditoId, solicitudId, clienteId, monto` | `CREDITO_DESEMBOLSADO` |
| `pago.aplicado` | cartera | `creditoId, clienteId, numeroCuota, valor, saldoPendiente` | `PAGO_APLICADO` |

Como `solicitud.aprobada` también llega a la cola de cartera, un mismo evento activa los dos servicios (reparto o *fan-out*).

**Validación.** El servicio no confía en lo que recibe: `eventoId` debe ser un UUID, `ocurridoEn` una fecha ISO-8601,
`clienteId` un texto no vacío de máximo 20 caracteres, los montos números mayores que cero (el saldo pendiente puede ser cero)
y `numeroCuota` un entero de al menos 1.

**Datos inválidos.** Un evento de un tipo conocido con datos inválidos lanza una excepción. El oyente lo reintenta hasta 3
veces en total con espera exponencial (`max-retries: 2`); si sigue fallando, lo rechaza sin reencolar y RabbitMQ lo envía,
por `x-dead-letter-exchange=crediya.eventos.dlx` y `x-dead-letter-routing-key=notificaciones.eventos.dlq`, a la cola de
mensajes muertos `notificaciones.eventos.dlq`. No se crea ninguna notificación.

**Tipos desconocidos.** Si llega un evento que coincide con un comodín pero que el servicio no conoce (por ejemplo,
`pago.reversado` de una versión futura), se confirma ("ack") y se ignora con una línea INFO: no crea notificación y no va a
la cola de mensajes muertos. Así un tipo de evento nuevo nunca ensucia la DLQ.

### Idempotencia

RabbitMQ entrega "al menos una vez": el mismo evento puede llegar repetido. La propia tabla `notificaciones` es el registro
de idempotencia: `evento_id` es `UNIQUE` y la inserción es `INSERT ... ON CONFLICT (evento_id) DO NOTHING`, una sola
instrucción atómica que informa si insertó una fila. Si dos entregas del mismo evento llegan a la vez, solo una inserta. No hay
tabla `eventos_procesados` ni tarea de limpieza: las notificaciones se conservan. La inserción se confirma en su propia
transacción, que dura una sola instrucción; por eso el caso de uso no necesita el patrón de dos clases (una sin transacción
que llama a otra transaccional) que usa cartera para los pagos.

### SMS: como máximo una vez

El SMS se envía **después** de guardar y confirmar la notificación, y **solo si la inserción añadió una fila**: un evento
repetido no envía nada. Un SMS no se puede deshacer, así que no puede ir dentro de la transacción: si esta se revirtiera
después de enviarlo, el cliente recibiría un aviso de algo que no quedó registrado.

La consecuencia es una garantía de **como máximo una vez**:

- Si el envío falla, se escribe una advertencia y no se relanza la excepción (relanzarla haría que RabbitMQ reintentara el
  evento, pero el reintento hallaría la fila ya guardada y no reenviaría nada). La notificación sigue visible en la API.
- Si el proceso cae entre el *commit* y el envío, ese SMS se pierde y no se reenvía.

Dar entrega garantizada de SMS exige otro mecanismo: un proveedor real tendría su propia bandeja de salida con reintentos, como
la que solicitudes y cartera usan para publicar eventos. La interfaz `EnviadorSms` es el punto donde se cambiaría el adaptador de
registro por el del proveedor.
