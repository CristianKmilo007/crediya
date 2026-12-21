# CrediYa con Docker

El archivo `docker-compose.yml` de la raíz define dos grupos de contenedores:

| Grupo | Contenedores | Cuándo arranca |
|---|---|---|
| Infraestructura | `postgres`, `redis`, `rabbitmq` | siempre |
| Aplicación (perfil `app`) | `solicitudes`, `cartera`, `notificaciones`, `web` | solo con `--profile app` |

## Requisitos

- Docker con BuildKit (Docker Desktop lo trae).
- Un archivo `.env` en la raíz con `JWT_SECRET` (mínimo 32 caracteres). Compose
  lo lee solo. La plantilla es `.env.example`.
  Compose usa `${JWT_SECRET:-}` (vacío si falta), no `${JWT_SECRET:?...}`, porque
  interpola también los servicios de perfiles inactivos: con `:?`, un
  `docker compose up -d` de solo la infraestructura fallaría sin `.env`. La
  protección no se pierde: cada servicio se niega a arrancar si el secreto está
  vacío o tiene menos de 32 caracteres, y `docker compose --profile app up`
  queda en `Exited` con ese error en `docker compose logs <servicio>`.

> **Credenciales de PostgreSQL y RabbitMQ.** Ambos aplican usuario y clave solo
> cuando su carpeta de datos está vacía (primer arranque). Si cambia después las
> credenciales de `docker-compose.yml`, el volumen conserva las viejas. Hay dos
> caminos: borrar el volumen (`docker compose down -v`; **se pierden los datos**) o
> cambiarlas dentro del servidor (`ALTER USER ... PASSWORD ...`,
> `rabbitmqctl change_password ...`) y luego actualizar la configuración.

## Solo la infraestructura

Para desarrollar los servicios desde el IDE y el frontend con `npm start`:

```bash
docker compose up -d
docker compose ps
```

PostgreSQL queda en `localhost:5440`, Redis en `6379`, RabbitMQ en `5672` y su
consola en <http://localhost:15672> (usuario y clave `crediya`).

## Toda la aplicación

```bash
docker compose --profile app up -d --build
docker compose ps
```

- La primera construcción tarda varios minutos (descarga Maven y las
  dependencias); las siguientes reutilizan la caché.
- Los tests no se ejecutan al construir las imágenes: los corre la integración
  continua.
- **Abra <http://localhost:8080>.** Solo el contenedor `web` publica un puerto
  (`127.0.0.1:8080`); nginx reenvía `/api` a los servicios por su nombre dentro
  de la red de Docker. Para otro puerto: `CREDIYA_WEB_PORT=9090` en el `.env` o
  en el entorno. `http://localhost:8080/healthz` responde `ok` (lo usa el
  healthcheck del contenedor y, en Kubernetes, las sondas).
- **Detenga antes los servicios que haya iniciado desde el IDE** (y `npm start`
  si usa el puerto 8080). Compartirían PostgreSQL, Redis y, sobre todo, las
  colas de RabbitMQ con los contenedores, y repartirían los eventos entre sí.
- Las imágenes se llaman `crediya/solicitudes:local`, `crediya/cartera:local`,
  `crediya/notificaciones:local` y `crediya/web:local`.

### Cómo se configuran

Compose pasa a cada servicio las variables que ya lee su `application.yml`
(`DB_*`, `REDIS_*`, `RABBITMQ_*`, `JWT_SECRET`, `SERVER_PORT`) con los nombres
de contenedor y la base de datos de cada uno. `SERVER_FORWARD_HEADERS_STRATEGY=native`
hace que el límite de simulaciones por IP use la IP real del cliente: nginx
sobrescribe `X-Forwarded-For` con la dirección que ve, así que el navegador no
puede falsificarla.

Compose también pasa a cartera las variables de los pagos en línea
(`PAGOS_PASARELA`, `PAGOS_URL_RETORNO`, `OPENPAY_MERCHANT_ID`,
`OPENPAY_PRIVATE_KEY` y `OPENPAY_URL_BASE`), que lee del `.env` de la raíz. Por
defecto el pago es simulado; la llave privada nunca se escribe en el archivo de
Compose. Con Openpay, el cliente elige en su página de pago tarjeta, PSE o
efectivo en tienda. Los plazos (`PAGOS_VIGENCIA_INTENTO`, 60 min, y
`PAGOS_VIGENCIA_PAGO_EN_CURSO`, 2 h) no se pasan desde Compose: rigen sus
valores por defecto. Guía: [`docs/pagos-openpay.md`](../../docs/pagos-openpay.md).

### nginx (imagen `web`)

La configuración de nginx es una **plantilla**: `frontend/nginx/default.conf.template`.
Al arrancar, la imagen ejecuta `envsubst` y deja el resultado en
`/etc/nginx/conf.d/default.conf`, así que la misma imagen sirve en Compose y en
Kubernetes (ver `infra/k8s/README.md`). Variables, con los valores de Compose
fijados en el `Dockerfile`:

| Variable | Valor en Compose | Para qué |
|---|---|---|
| `NGINX_ENTRYPOINT_LOCAL_RESOLVERS` | `1` | Lee los servidores DNS de `/etc/resolv.conf` (`127.0.0.11` en Docker). |
| `CREDIYA_SOLICITUDES_UPSTREAM` | `solicitudes:8081` | Host y puerto de cada servicio. |
| `CREDIYA_CARTERA_UPSTREAM` | `cartera:8082` | |
| `CREDIYA_NOTIFICACIONES_UPSTREAM` | `notificaciones:8083` | |
| `CREDIYA_REAL_IP_FROM` | `127.0.0.1/32` | Proxies de los que se acepta `X-Forwarded-For`. El valor por defecto no confía en nadie. |

Además: las visitas de página del navegador (`Sec-Fetch-Mode: navigate`) que
llegan por `127.0.0.1` se redirigen con `307` a `localhost` con el mismo puerto,
porque el entorno de pruebas de Openpay devuelve al cliente a `127.0.0.1` y la
sesión pertenece al origen `localhost`; `server_tokens off` (la cabecera `Server` no muestra la versión); las
cabeceras `X-Forwarded-Host`, `-Port`, `-Prefix` y `Forwarded` que mande el
cliente se descartan; solo los archivos con hash en el nombre
(`main-XXXXXXXX.js`, fuentes) llevan `immutable`, el resto (`favicon.ico`,
`index.html`) se revalida; y si un servicio está caído, `/api` responde
`502`/`503`/`504` con `{"codigo":"SERVICIO_NO_DISPONIBLE","mensaje":"..."}` en
vez de la página HTML de nginx (la SPA muestra "No fue posible conectar con el
servidor").

### Límite de simulaciones en Docker Desktop

Compose pasa la variable `SIMULACION_LIMITE_POR_MINUTO` a solicitudes (30 por
defecto, `0` lo desactiva). Para una prueba de carga súbala antes de levantar la
pila, por ejemplo `$env:SIMULACION_LIMITE_POR_MINUTO = 100000` en PowerShell o una
línea en `.env`; ver `load-tests/README.md`. Vuelva al valor normal al terminar.

El límite es de 30 simulaciones por minuto y por IP. En Docker Desktop todo el
tráfico del navegador llega a nginx desde la IP de la puerta de enlace del
puente de Docker, así que **el navegador y la prueba de humo comparten un solo
cupo**: tras muchas simulaciones seguidas verá `429 LIMITE_EXCEDIDO` hasta que
pase el minuto. En un servidor real cada cliente tiene su propio cupo.

## Prueba de humo

Con la aplicación arriba:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1
```

`-ExecutionPolicy Bypass` vale solo para ese proceso y no cambia la configuración
del equipo. Parámetros: `-BaseUrl` (por defecto `http://localhost:8080`) y
`-TimeoutSeconds` (espera máxima por paso, 180 s). El script recorre ingreso,
simulación, solicitud, aprobación, crédito en cartera, pago, pago duplicado,
rechazo y notificaciones; imprime una línea `OK` o `FAIL` por paso y termina con
código 1 en el primer fallo. Antes de empezar espera a que respondan las tres
rutas (simulaciones `200`, créditos y notificaciones `401` sin token). Funciona
en Windows PowerShell 5.1 y en PowerShell 7. La simulación tiene límite por IP
(ver arriba); si lo alcanza, espere un minuto.

## Detener

Para detener solo la aplicación y dejar la infraestructura en marcha:

```bash
docker compose --profile app stop solicitudes cartera notificaciones web
```

No use `docker compose down -v`: borra el volumen con los datos de PostgreSQL.
