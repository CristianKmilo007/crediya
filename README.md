# CrediYa

CrediYa es una aplicación de demostración de **crédito bancario**: un cliente
simula un crédito y lo solicita; un analista lo aprueba o lo rechaza; el crédito
aprobado se **desembolsa** y entra a la cartera; el cliente **paga sus cuotas**, y
cada paso deja una **notificación**. Está construida para usar, de forma real y
explicable, las 14 tecnologías de la vacante: tres servicios Spring Boot con su
propia base de datos, un frontend Angular, eventos por RabbitMQ, Redis,
contenedores, Kubernetes, CI/CD hacia GitHub Container Registry y EC2, y una prueba de carga con
JMeter.

> Estado honesto: las pruebas, Compose y la prueba de humo se ejecutaron en la
> máquina del autor. GitHub Actions, GHCR y el despliegue en k3s sobre EC2 ya
> corrieron; JMeter, solo en local. Vea [Estado](#estado).

## Demo en línea

<https://w3a79yycm8.execute-api.us-east-1.amazonaws.com>

Solo responde mientras la instancia EC2 está encendida; apagada, muestra
`Service Unavailable`. Para ingresar, use los
[usuarios de demostración](#usuarios-de-demostración).

## Las 14 tecnologías de la vacante

| # | Tecnología | Dónde se usa | Para qué |
|---|---|---|---|
| 1 | **Java 21** | `services/*/src/main/java` | Los tres servicios: `record`, interfaces `sealed`, `switch` con patrones |
| 2 | **JavaScript** | `frontend/src` (TypeScript, que compila a JavaScript) y `frontend/proxy.conf.mjs` (JavaScript puro) | Toda la lógica del navegador; el proxy de desarrollo |
| 3 | **Angular 21** | `frontend/` | SPA con componentes standalone, *signals*, rutas perezosas, guards e interceptors |
| 4 | **Spring Boot 4.2** | `services/solicitudes`, `services/cartera`, `services/notificaciones` | API REST, seguridad (OAuth2 resource server), JPA, mensajería, Actuator |
| 5 | **PostgreSQL 17** | `services/*/src/main/resources/db/migration` (Flyway), `infra/docker/postgres/init` | Una base por servicio: `solicitudes_db`, `cartera_db`, `notificaciones_db` |
| 6 | **Redis 7.4** | `services/solicitudes/src/main/java/co/crediya/solicitudes/infrastructure/adapter/in/web/LimiteSimulacionInterceptor.java`, `services/solicitudes/src/main/java/co/crediya/solicitudes/infrastructure/adapter/out/cache/TasaVigenteLector.java`, `services/cartera/src/main/java/co/crediya/cartera/infrastructure/adapter/out/cache/IdempotenciaPagoRedisAdapter.java` | Límite de peticiones, caché de la tasa vigente e idempotencia de pagos |
| 7 | **RabbitMQ 4** | `services/*/.../RabbitConfig.java`, `.../adapter/out/messaging/OutboxRelay.java`, los `*Listener.java` | Eventos entre servicios con *outbox*, confirmaciones, reintentos y colas de mensajes muertos |
| 8 | **Amazon EC2** | `infra/ec2/bootstrap.sh`, `infra/ec2/enlace-https.yaml`, `docs/ec2.md`, `.github/workflows/deploy.yml` | Una instancia con k3s donde se despliega la pila, y un link público con https |
| 9 | **Docker** | `services/*/Dockerfile`, `frontend/Dockerfile`, `docker-compose.yml` | Imágenes multietapa y la pila local completa |
| 10 | **Kubernetes** | `infra/k8s/base`, `infra/k8s/overlays/local`, `infra/k8s/overlays/ec2` | Manifiestos con kustomize, sondas, HPA, Ingress de Traefik |
| 11 | **Git** | una rama por cambio, con pull requests a `main`; `.gitattributes`, `.gitignore` | Commits convencionales pequeños, uno por unidad de trabajo |
| 12 | **JMeter 5.6** | `load-tests/simulaciones.jmx`, `load-tests/ejecutar.ps1` | Prueba de carga de `GET /api/simulaciones` con informe HTML |
| 13 | **Artifactory** → reemplazado por **GitHub Container Registry** | `.github/workflows/cd.yml`, [`docs/ghcr.md`](docs/ghcr.md) | Registro de las imágenes. JFrog ya no ofrece plan gratuito en la nube a cuentas nuevas (solo 14 días de prueba); GHCR es gratuito para imágenes públicas |
| 14 | **DDD** | `services/*/src/main/java/co/crediya/*/domain` | Contextos delimitados, agregados, objetos de valor y eventos de dominio |

Además: GitHub Actions (`.github/workflows/`), Flyway, Testcontainers, ArchUnit,
Vitest y Tailwind con la biblioteca de componentes Zard UI.

## La arquitectura en breve

Tres **contextos delimitados**, cada uno un servicio Spring Boot con su propia base
de datos (una instancia de PostgreSQL con tres bases). Cada servicio usa
**arquitectura hexagonal** (`domain` ← `application` ← `infrastructure`, vigilada
por ArchUnit). Los servicios **no se llaman por HTTP**: se comunican solo con
**eventos** por RabbitMQ, publicados con el patrón *transactional outbox*. Redis
sirve de caché, límite de peticiones e idempotencia. El navegador habla con un
solo origen: nginx (contenedor `web`) sirve la SPA Angular y reenvía `/api` al
servicio correcto.

```mermaid
flowchart LR
    nav["Navegador"] --> web["web: nginx + Angular"]
    web -->|"/api/auth, /api/simulaciones, /api/solicitudes"| sol["solicitudes :8081"]
    web -->|"/api/creditos"| car["cartera :8082"]
    web -->|"/api/notificaciones"| not["notificaciones :8083"]
    sol --> pg[("PostgreSQL: 3 bases")]
    car --> pg
    not --> pg
    sol --> rd[("Redis")]
    car --> rd
    sol -->|"solicitud.aprobada, solicitud.rechazada"| mq{{"RabbitMQ: crediya.eventos"}}
    car -->|"credito.desembolsado, pago.aplicado"| mq
    mq --> car
    mq --> not
```

Más detalle, con diagramas de secuencia y las decisiones: [`docs/arquitectura.md`](docs/arquitectura.md).

## Inicio rápido

### Requisitos

- **Java 21** (con `JAVA_HOME`), **Node 22** (con npm 10) y **Docker Desktop**.
- Opcionales: **JMeter** (prueba de carga) y **Kubernetes** de Docker Desktop
  (overlay local).
- Los comandos de abajo son de **PowerShell**, desde la raíz del repositorio.

### Paso común: el archivo `.env`

Los servicios necesitan `JWT_SECRET` (mínimo 32 caracteres). Cree el archivo `.env`
de la raíz (Git lo ignora; la plantilla es `.env.example`) con un valor aleatorio.
El comando **solo lo crea si no existe**: si ya tiene un `.env` (con sus propios
valores, por ejemplo `CREDIYA_WEB_PORT`), lo deja intacto.

```powershell
if (Test-Path .env) {
    Write-Host '.env ya existe y se dejó sin cambios. Verifique que tenga JWT_SECRET de 32 o más caracteres.'
} else {
    $bytes = New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    "JWT_SECRET=" + (($bytes | ForEach-Object { $_.ToString('x2') }) -join '') | Set-Content -Encoding ascii .env
}
```

### Opción A: infraestructura en Docker, servicios desde el IDE y `ng serve`

Para desarrollar. Ver también el README de cada servicio.

```powershell
docker compose up -d --wait            # PostgreSQL (127.0.0.1:5440), Redis, RabbitMQ
```

En tres terminales, cada una abierta en la raíz del repositorio (o tres configuraciones de ejecución del IDE):

```powershell
cd services\solicitudes;    .\mvnw.cmd spring-boot:run     # terminal 1, puerto 8081
cd services\cartera;        .\mvnw.cmd spring-boot:run     # terminal 2, puerto 8082
cd services\notificaciones; .\mvnw.cmd spring-boot:run     # terminal 3, puerto 8083
```

Y el frontend:

```powershell
cd frontend
npm ci
npm start                                                  # http://localhost:4200
```

`npm start` reenvía `/api/...` a los tres puertos (`frontend/proxy.conf.mjs`).
Guía del frontend: [`frontend/README.md`](frontend/README.md).

### Opción B: todo en Docker Compose

```powershell
docker compose --profile app up -d --build --wait
```

La primera construcción tarda varios minutos. Abra <http://localhost:8080>. La
consola de RabbitMQ está en <http://localhost:15672> (usuario y clave `crediya`).
Detenga antes los servicios que tenga abiertos en el IDE: compartirían las colas.
Luego la prueba de humo (recorre el flujo completo y falla en el primer error):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1
```

Guía: [`infra/docker/README.md`](infra/docker/README.md).

### Opción C: Kubernetes local (Docker Desktop)

Requiere activar Kubernetes en Docker Desktop (*Settings > Kubernetes*). Detenga
antes los contenedores de la aplicación de Compose.

```powershell
docker compose --profile app build                       # construye las imágenes crediya/*:local
kubectl apply -f infra/k8s/namespace.yaml
Copy-Item infra/k8s/secrets.env.example infra/k8s/secrets.env   # edite los valores (JWT_SECRET de 32+ caracteres)
kubectl create secret generic crediya-secrets --from-env-file=infra/k8s/secrets.env -n crediya
kubectl apply -k infra/k8s/overlays/local
kubectl get pods -n crediya -w                           # espere a que todo quede 1/1 Running
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1 -BaseUrl http://localhost:30080
```

La aplicación queda en <http://localhost:30080>. Para solo ver los manifiestos
sin cluster: `kubectl kustomize infra/k8s/overlays/local`. Guía:
[`infra/k8s/README.md`](infra/k8s/README.md).

### Usuarios de demostración

| Usuario | Clave | Rol | Nombre |
|---|---|---|---|
| `cliente1` | `cliente123` | CLIENTE (`CLI-001`) | Ana Gómez |
| `cliente2` | `cliente123` | CLIENTE (`CLI-002`) | Luis Pérez |
| `iassoftware` | `iassoftware123` | CLIENTE (`CLI-003`) | IAS Software |
| `keppri` | `keppri123` | CLIENTE (`CLI-004`) | Keppri |
| `analista1` | `analista123` | ANALISTA | Marta Ríos |

Son solo de demostración (en memoria, con clave BCrypt). Un cliente simula (sin
ingresar), solicita y paga, y guarda tarjetas en «Mis tarjetas» si Openpay está activo; el analista aprueba o rechaza desde `/analista`.

### Pagos en línea con Openpay (modo de prueba)

Por defecto, pagar una cuota usa el **pago simulado**: el cliente confirma un
diálogo y la cuota queda pagada, sin pasarela. Si prefiere un pago de verdad,
pero sin dinero real, puede activar el *sandbox* de Openpay Colombia con
`PAGOS_PASARELA=openpay` y las variables `OPENPAY_MERCHANT_ID` y
`OPENPAY_PRIVATE_KEY` (van en el `.env`, nunca en el repositorio). En la página
de pago de Openpay el cliente elige tarjeta (crédito o débito), PSE o efectivo
en una tienda. Con `OPENPAY_PUBLIC_KEY` (la llave pública `pk_...`, también en
el `.env`) el cliente además puede guardar tarjetas en «Mis tarjetas» y pagar una
cuota con una de ellas, sin que CrediYa vea nunca el número. Un pago en curso se limita con `PAGOS_VIGENCIA_PAGO_EN_CURSO`
(2 h por defecto, mayor que `PAGOS_VIGENCIA_INTENTO`). La guía
completa, con configuración, pruebas y límites, está en
[`docs/pagos-openpay.md`](docs/pagos-openpay.md).

## Pruebas

```powershell
Push-Location services\solicitudes; .\mvnw.cmd -B test; Pop-Location     # unitarias, MockMvc y ArchUnit (sin Docker)
Push-Location services\solicitudes; .\mvnw.cmd -B verify; Pop-Location   # además las de integración *IT (Testcontainers, con Docker)
Push-Location frontend; npm test; Pop-Location                            # Vitest, una sola ejecución
```

Niveles, qué prueba cada uno y cómo correrlo: [`docs/pruebas.md`](docs/pruebas.md).

## CI/CD, GHCR, EC2 y prueba de carga

- **CI/CD** (GitHub Actions): `ci.yml` prueba cada cambio, `cd.yml` publica las
  imágenes desde `main`, `deploy.yml` despliega a mano a EC2. Guía:
  [`docs/ci-cd.md`](docs/ci-cd.md).
- **GitHub Container Registry**: nombres de las imágenes, cómo hacer públicos los
  paquetes y por qué no Artifactory: [`docs/ghcr.md`](docs/ghcr.md).
- **EC2**: instancia, k3s, secretos y despliegue paso a paso:
  [`docs/ec2.md`](docs/ec2.md).
- **Prueba de carga** con JMeter (`GET /api/simulaciones`, informe HTML y resumen
  con código de salida): [`load-tests/README.md`](load-tests/README.md).

## Estructura del proyecto

| Carpeta | Contenido |
|---|---|
| `.github/workflows/` | Flujos de GitHub Actions: `ci.yml`, `cd.yml`, `deploy.yml` |
| `docs/` | Arquitectura, pruebas, CI/CD, GHCR, EC2 y pagos con Openpay |
| `frontend/` | La SPA Angular 21 (`src/app`, `nginx`, `Dockerfile`) |
| `infra/docker/` | Guía de Compose y scripts SQL de inicio de PostgreSQL |
| `infra/ec2/` | `bootstrap.sh`: prepara k3s en la instancia. `enlace-https.yaml`: link público con https |
| `infra/k8s/` | Manifiestos kustomize: `base` y overlays `local` y `ec2` |
| `load-tests/` | Plan de JMeter, datos CSV y el ejecutor `ejecutar.ps1` |
| `scripts/` | `smoke-test.ps1`, la prueba de humo de punta a punta |
| `services/solicitudes/` | Contexto de solicitudes: simulación, solicitud, aprobación, login (emisor del JWT) |
| `services/cartera/` | Contexto de cartera: créditos, cuotas, pagos, movimientos |
| `services/notificaciones/` | Contexto de notificaciones: consume eventos y envía SMS simulados |
| `docker-compose.yml` | Infraestructura y, con el perfil `app`, la aplicación |
| `.env.example` | Plantilla de las variables compartidas (`.env` real, ignorado por Git) |

## Estado

| Qué | Resultado |
|---|---|
| Pruebas, imágenes y Docker Compose | Ejecutados en la máquina del autor: pruebas de los tres servicios y del frontend, prueba de humo (10 pasos, en Windows PowerShell 5.1 y PowerShell 7) y flujos del cliente y del analista en el navegador |
| GitHub Actions | `ci.yml`, `cd.yml` y `deploy.yml` corren en GitHub desde el 20/12/2026. CI en cada push; CD publica tras un CI verde en `main`; Deploy EC2 es manual y pide aprobación |
| GHCR | Las cuatro imágenes están publicadas y son públicas; la etiqueta es el SHA corto del commit |
| EC2 y Kubernetes | El 20/12/2026, `bootstrap.sh` preparó k3s en una `m7i-flex.large` (Ubuntu 24.04) y Deploy EC2 aplicó el overlay `ec2` (un solo nodo). Desde el 22/12/2026 usa Openpay en modo de prueba |
| Link público | El 22/12/2026 respondió bien 60 de 60 peticiones, 0,35 s en promedio |
| JMeter 5.6.3 | El 20/12/2026, en local contra Compose: 10 usuarios, 2 minutos, 9.823 peticiones, 0 errores, p95 de 17 ms y unas 92 peticiones por segundo, con el límite de simulaciones elevado. La pausa del plan limita ese ritmo: no es una cifra de capacidad |

**No se ha ejecutado:**

- El overlay `local` en un cluster: solo se renderizó con `kubectl kustomize`.
- JMeter contra EC2.
- La prueba de humo contra EC2.

## Publicar su propia copia

1. Suba el código a su repositorio y, tras la primera ejecución de CD en `main`,
   haga públicos los cuatro paquetes: [`docs/ghcr.md`](docs/ghcr.md).
2. Lance la instancia, prepárela, despliegue y cree el link público:
   [`docs/ec2.md`](docs/ec2.md).
3. Instale JMeter y corra la prueba de carga:
   [`load-tests/README.md`](load-tests/README.md).
4. Active Kubernetes en Docker Desktop para probar el overlay `local`.
