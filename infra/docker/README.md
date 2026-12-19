# CrediYa con Docker

El archivo `docker-compose.yml` de la raíz define dos grupos de contenedores:

| Grupo | Contenedores | Cuándo arranca |
|---|---|---|
| Infraestructura | `postgres`, `redis`, `rabbitmq` | siempre |
| Aplicación (perfil `app`) | `solicitudes`, `cartera`, `notificaciones`, `web` | solo con `--profile app` |

## Requisitos

- Docker con BuildKit (Docker Desktop lo trae).
- Un archivo `.env` en la raíz con `JWT_SECRET` (mínimo 32 caracteres). Compose
  lo lee solo; si falta, `docker compose --profile app ...` falla con un mensaje claro.
  La plantilla es `.env.example`.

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
  en el entorno.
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
código 1 en el primer fallo. La simulación tiene límite por IP; si lo alcanza
tras muchas ejecuciones seguidas, espere un minuto.

## Detener

Para detener solo la aplicación y dejar la infraestructura en marcha:

```bash
docker compose --profile app stop solicitudes cartera notificaciones web
```

No use `docker compose down -v`: borra el volumen con los datos de PostgreSQL.
