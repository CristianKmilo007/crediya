# Pruebas de CrediYa

Un mapa de los niveles de prueba: qué demuestra cada uno, dónde vive y el comando
exacto para correrlo. Los comandos son de **PowerShell**, desde la raíz del
repositorio (en Linux o macOS use `./mvnw` en lugar de `.\mvnw.cmd`).

> **Sobre TDD.** El proyecto **no se hizo con TDD**: fue una decisión (se construyó
> el código y, junto con él, sus pruebas, pero no se escribió primero la prueba
> que falla). Conviene decirlo con claridad: las pruebas se escribieron
> **con** el código, no **antes**, y varios defectos que encontraron las revisiones
> posteriores se corrigieron reproduciéndolos primero con una prueba.

## Resumen

| Nivel | Qué demuestra | Dónde | Necesita |
|---|---|---|---|
| Unitarias de dominio | Las reglas de negocio puras (dinero, cuotas, estados) | `services/*/src/test/java/.../domain` | Solo Java |
| Unitarias de aplicación | La orquestación de cada caso de uso con sus puertos simulados | `services/*/src/test/java/.../application/usecase/CasosDeUsoTest.java` | Solo Java |
| Capa web (MockMvc) | Formas HTTP, validación, códigos de error y seguridad por rol | `.../infrastructure/adapter/in/web` | Solo Java |
| Otras unitarias de infraestructura | Relay del outbox, oyentes, caché, límite de peticiones, propiedades JWT | `.../infrastructure/...` | Solo Java |
| ArchUnit | La regla de dependencias hexagonal | `services/*/src/test/java/.../architecture/ArquitecturaTest.java` | Solo Java |
| Integración (`*IT`) | Servicio real con PostgreSQL, Redis y RabbitMQ reales | `services/*/src/test/java/**/*IT.java` | Docker |
| Frontend (Vitest) | Servicios HTTP, interceptors, guards, stores y pantallas | `frontend/src/**/*.spec.ts` | Node |
| Prueba de humo | El flujo completo contra la pila en marcha | `scripts/smoke-test.ps1` | La pila (Compose o Kubernetes) |
| Carga (JMeter) | Rendimiento y límite de peticiones de `GET /api/simulaciones` | `load-tests/` | JMeter y la pila |
| CI | Todo lo anterior en cada cambio | `.github/workflows/ci.yml` | GitHub |

## 1. Unitarias de dominio, de aplicación y de la capa web

- **Dominio** (`.../domain/*Test.java`): `Solicitud` (aprobar y rechazar solo desde
  `PENDIENTE`, regla del 30 %, eventos registrados), `Dinero` (escala 2, redondeo
  *half even*, nunca negativo), `CalculadoraCuota` y `TasaInteres` (amortización
  francesa), `PoliticaCredito` (rangos de monto y plazo) en solicitudes; `Credito`
  (pagos en orden, nunca dos veces, estado `PAGADO` al pagar la última) y `Dinero` en
  cartera; `Notificacion` en notificaciones. **Sin Spring, sin base de datos**:
  corren en milisegundos.
- **Casos de uso** (`CasosDeUsoTest.java`, uno por servicio): con puertos simulados
  (Mockito) verifican que cada caso de uso guarda, publica el evento y traduce los
  errores.
- **Capa web** (`*ControllerTest`, `SeguridadJwtTest`, `AuthControllerTest`):
  MockMvc levanta solo la capa web. Comprueban los códigos (400, 401, 403, 404, 409,
  422, 429), el cuerpo de error `{codigo, mensaje, detalles}` y que cada ruta
  exija el rol correcto y que cualquier otra caiga en *deny by default*.
- **Resto**: `OutboxRelayTest` (publicación, reintentos), `SolicitudAprobadaListenerTest`
  y `EventoListenerTest` (conversión de eventos, tipos desconocidos, datos
  inválidos), `LimiteSimulacionInterceptorTest`, `TasaVigenteCacheTest`,
  `IdempotenciaPagoRedisAdapterTest`, `JwtPropertiesTest` (el secreto corto o vacío se
  rechaza), `EnviadorSmsLogAdapterTest`.

```powershell
Push-Location services\solicitudes;    .\mvnw.cmd -B test; Pop-Location
Push-Location services\cartera;        .\mvnw.cmd -B test; Pop-Location
Push-Location services\notificaciones; .\mvnw.cmd -B test; Pop-Location
```

`mvn test` (Surefire) ejecuta las clases `*Test`; no necesita Docker.

## 2. ArchUnit: la arquitectura como prueba

`architecture/ArquitecturaTest.java` (uno por servicio) importa las clases de
producción y verifica, entre otras reglas, que el dominio solo dependa del JDK,
que la aplicación solo dependa del dominio (y de `@Transactional`), que ninguna capa
interna conozca a la infraestructura, que los casos de uso no sean `final` ni usen
estereotipos de Spring y que solo la infraestructura use JPA. Si alguien rompe la
regla de dependencias, **falla la construcción**. Se ejecutan con `mvnw -B test`
(mismo comando de arriba). Reglas completas: [`arquitectura.md`](arquitectura.md), §4.

## 3. Integración (`*IT`)

Clases como `FlujoHttpIT` (login → solicitar → aprobar por HTTP), `OutboxRelayIT`
(el evento llega a una cola con el `message_id` correcto), `PersistenciaYOutboxIT`,
`DesembolsoPorEventoIT` (un evento crea el crédito y el repetido se ignora),
`PagoHttpIT` y `LiberacionDeLlaveIT` (la llave de idempotencia y su liberación),
`EventosIT` y `ApiHttpIT` (notificaciones). Levantan el servicio completo con
**Testcontainers**: PostgreSQL 17, Redis 7.4 y RabbitMQ 4 (notificaciones, que no
usa Redis, levanta solo PostgreSQL y RabbitMQ), en contenedores propios y
efímeros (no tocan los de Compose). Cubren migraciones de Flyway, transacciones,
el outbox real, los oyentes reales, el límite de peticiones y los errores que solo
aparecen con el servidor real (por ejemplo, una URL rechazada por el cortafuegos de
Spring Security).

```powershell
Push-Location services\solicitudes; .\mvnw.cmd -B verify; Pop-Location   # unitarias + IT (Failsafe)
```

Requiere **Docker en ejecución**. `verify` corre primero las unitarias y luego las
`*IT` con Failsafe.

## 4. Frontend (Vitest)

`npm test` ejecuta `ng test --watch=false`: Vitest sobre jsdom, sin zone.js ni
navegador real. Cubre el store de sesión, los interceptors, los guards, la
proyección de amortización, los formatos de dinero y fecha, y cada pantalla (forma
de las peticiones con `provideHttpClientTesting()`, estados vacío y de error,
validaciones, el flujo de pago con su `Idempotency-Key`, la bandeja del analista).
Detalle: [`frontend/README.md`](../frontend/README.md), sección *Pruebas*.

```powershell
Push-Location frontend; npm ci; npm test; npm run build; Pop-Location
```

`npm run build` compila para producción (es también una comprobación: falla con
errores de tipos o de plantillas).

## 5. Prueba de humo

`scripts/smoke-test.ps1` recorre el flujo completo **a través de nginx**, como el
navegador: ingreso de cliente y analista, simulación, solicitud, aprobación, el
crédito que aparece en cartera tras viajar por RabbitMQ, un pago, el mismo pago con
la misma `Idempotency-Key` (409), una segunda solicitud rechazada y las
notificaciones. Imprime `OK` o `FAIL` por paso (10 en total) y termina con código 1
en el primer fallo. Funciona en Windows PowerShell 5.1 y en PowerShell 7.

```powershell
docker compose --profile app up -d --build --wait
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1
# contra Kubernetes local:
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1 -BaseUrl http://localhost:30080
```

## 6. Carga con JMeter

`load-tests/simulaciones.jmx` castiga `GET /api/simulaciones` con 30 pares
`monto,plazo` válidos, usuarios, rampa y duración configurables. `ejecutar.ps1` lo
corre en modo CLI, genera el informe HTML y **resume el JTL** (muestras, correctas,
429, fallidas y tasa de error), con código de salida 1 si algo falló que no sea el
límite (con `-ResumirJtl`, además, 4 si el archivo no existe y 5 si no se pudo
resumir). Guía completa: [`load-tests/README.md`](../load-tests/README.md).

Se ejecutó el 20/12/2026 con JMeter 5.6.3 en la máquina del autor, contra
Compose y con el límite de simulaciones elevado: 10 usuarios durante 2 minutos,
9.823 peticiones, 0 errores, p95 de 17 ms y unas 92 peticiones por segundo. **No
es una cifra de capacidad**: ese ritmo lo limita la pausa del plan, no la
aplicación. No se ha ejecutado contra EC2.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1
# solo resumir un JTL existente, sin JMeter:
powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 -ResumirJtl load-tests/resultados/<fecha>/resultados.jtl
```

## 7. Trabajos de CI (`ci.yml`)

Cuatro trabajos, en cada *push* y en pull requests de forks. Corren en GitHub
desde el 20/12/2026.

| Trabajo | Qué hace |
|---|---|
| `servicios` | `./mvnw -B -ntp verify` de cada servicio (matriz): unitarias, ArchUnit e integración con Testcontainers |
| `frontend` | `npm ci`, `npm test`, `npm run build` |
| `infra` | Valida `docker-compose.yml`, renderiza los dos overlays de Kubernetes, compara las dos copias del SQL de inicio, `shellcheck` de los scripts de EC2 y analiza la sintaxis de los `.ps1` |
| `e2e` | Levanta la pila con Compose (con un `JWT_SECRET` aleatorio) y corre la prueba de humo con `pwsh` |

Más en [`ci-cd.md`](ci-cd.md).

## Cuántas pruebas hay (y cómo se contó)

Cifras contadas el 19/12/2026 con `rg` sobre el código, **contando anotaciones**,
no ejecuciones (`rg -c` imprime un conteo por archivo; el total es la suma): una prueba parametrizada cuenta una vez aunque ejecute varios
casos, así que el informe de Maven o de Vitest muestra más.

```powershell
# unitarias por servicio (@Test y @ParameterizedTest en clases *Test)
rg -c '^\s*@(Test|ParameterizedTest)' services/solicitudes/src/test --glob '*Test.java'
# integración (clases *IT)
rg -c '^\s*@(Test|ParameterizedTest)' services/solicitudes/src/test --glob '*IT.java'
# reglas de ArchUnit
rg -c '@ArchTest' services/solicitudes/src/test
# frontend: archivos y casos
rg --files frontend/src -g '*.spec.ts'
rg -c '^\s*(it|test)\(' frontend/src -g '*.spec.ts'
```

| Servicio | `@Test` y `@ParameterizedTest` en `*Test` | `@Test` y `@ParameterizedTest` en `*IT` | Reglas `@ArchTest` |
|---|---|---|---|
| solicitudes | 123 | 16 | 8 |
| cartera | 88 | 25 | 9 |
| notificaciones | 48 | 22 | 9 |

Frontend: **36** archivos `*.spec.ts` y **277** llamadas `it(`/`test(` (las
tablas `it.each` generan más casos al ejecutarse). Los totales exactos de una
ejecución salen de Maven (`Tests run:`) y de Vitest.
