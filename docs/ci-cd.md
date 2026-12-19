# CI/CD con GitHub Actions

Tres flujos en `.github/workflows/`. La idea: **CI** revisa cada cambio, **CD**
publica las imágenes cuando el cambio llega a `main`, y el **despliegue** a EC2 es
una decisión manual.

```text
push / pull request de un fork ──► CI (ci.yml) ──► ¿verde?
CI verde en un push a main ───────► CD (cd.yml)  ──► imágenes en Artifactory (etiqueta = SHA corto)
usted, a mano, desde main ────────► Deploy EC2 (deploy.yml, etiqueta) ──► k3s en la instancia
```

## Qué hace cada flujo

| Flujo | Cuándo corre | Qué hace |
|---|---|---|
| `ci.yml` | Cada push y cada pull request **de un fork**. Un pull request de una rama del mismo repositorio se omite: el push de esa rama ya lo cubre | `servicios`: `./mvnw verify` de cada servicio (unitarias + integración con Testcontainers). `frontend`: `npm ci`, `npm test`, `npm run build`. `infra`: valida Compose, renderiza los dos overlays de Kubernetes, compara las dos copias del SQL, `shellcheck` y la sintaxis de PowerShell. `e2e`: levanta la pila con Compose y corre la prueba de humo. |
| `cd.yml` | Al terminar el CI en verde de un push a `main` (`workflow_run`), y a mano solo desde `main` | Construye el commit que probó el CI. Si hay secretos de Artifactory, construye y publica `solicitudes`, `cartera`, `notificaciones` y `web` con el SHA corto como etiqueta. Si no, termina bien con un aviso. |
| `deploy.yml` | Solo a mano, solo desde `main` | Fija las imágenes del overlay `ec2`, renderiza, aplica por SSH y espera el despliegue de los 4 Deployments y los 3 StatefulSets. Usa el entorno `ec2` (secretos propios, solo `main`, revisor obligatorio). |

**Importante:** GitHub solo dispara un `workflow_run` cuando el archivo del flujo
(`cd.yml`) ya está en la rama por defecto. Mientras `cd.yml` no esté en `main`,
CD no se ejecuta solo (sí se puede lanzar a mano desde `main`).

El CI no necesita secretos: las pruebas reciben su clave JWT desde el `pom.xml`
y el trabajo `e2e` genera una al azar (no existe `.env` en CI). La única
excepción es el espejo opcional de Maven, que usa un token de **solo lectura** y
únicamente en eventos `push`: en un pull request nunca se usa, porque el código
del pull request podría leerlo.

## Secretos y variables

| Nombre | Dónde | Tipo | Quién lo usa | Obligatorio |
|---|---|---|---|---|
| `ARTIFACTORY_REGISTRY` | Repositorio | Secret | cd, deploy | Para publicar y desplegar |
| `ARTIFACTORY_USER` | Repositorio | Secret | cd | Para publicar |
| `ARTIFACTORY_TOKEN` | Repositorio | Secret | cd | Para publicar (token con permiso de escritura) |
| `ARTIFACTORY_MAVEN_USER` | Repositorio | Secret | ci (espejo, solo push) | No |
| `ARTIFACTORY_MAVEN_TOKEN` | Repositorio | Secret | ci (espejo, solo push) | No; debe ser un token de **solo lectura**, distinto del de publicación |
| `ARTIFACTORY_REPOSITORY` | Repositorio | Variable | cd, deploy | No (`crediya-docker`) |
| `ARTIFACTORY_MAVEN_URL` | Repositorio | Variable | ci | No (espejo de Maven) |
| `EC2_SSH_KEY` | Entorno `ec2` | Secret | deploy | Para desplegar |
| `EC2_HOST_KEY` | Entorno `ec2` | Secret | deploy | No (muy recomendado) |
| `EC2_HOST` | Entorno `ec2` | Variable | deploy | No (también es una entrada) |
| `EC2_USER` | Entorno `ec2` | Variable | deploy | No (`ubuntu`) |

Cómo obtenerlos: `docs/artifactory.md` y `docs/ec2.md`.

### Quién puede leer los secretos del repositorio

**Cualquier colaborador con permiso de escritura puede leer los secretos del
repositorio**: basta con que suba una rama con un flujo que los imprima o los
envíe fuera; ese flujo corre en su rama con los secretos, diga lo que diga
`main`. Solo los **secretos de entorno con una política de ramas** (el entorno `ec2`
restringido a `main`) quedan protegidos de eso. Consecuencias aquí:

- El token de Maven (`ARTIFACTORY_MAVEN_TOKEN`) es de **solo lectura**: la
  exposición es pequeña.
- El token de publicación (`ARTIFACTORY_TOKEN`, con escritura) también es un
  secreto del repositorio. En un equipo debería moverse a un entorno restringido a
  `main`, como los de despliegue. En esta demostración, con un solo colaborador
  (usted), el riesgo es asumido.
- No se cambió `ci.yml` por esto: limitar el espejo de Maven a `main` no añadiría
  protección real, porque quien escribe en el repositorio puede editar el flujo.
- Un entorno protegido en repositorios privados depende del plan de GitHub (vea
  `docs/ec2.md`, paso 6).

## Cómo leer un fallo

- **`servicios`**: abra el paso *Compilar y probar*. Si fallan pruebas, descargue
  el artefacto `informes-<servicio>` (informes de surefire y failsafe). Las
  pruebas de integración necesitan Docker; el runner lo trae.
- **`frontend`**: el error de `npm test` o de `ng build` aparece en el paso que
  falló. Reprodúzcalo con `npm ci && npm test` en `frontend/`.
- **`infra`**: cada paso es una revisión. *Comparar SQL* falla si cambió una sola
  de las dos copias (`infra/docker/postgres/init/` y `infra/k8s/base/init/`).
- **`e2e`**: al fallar imprime las últimas 200 líneas de cada contenedor. Busque
  el primero en reiniciarse o el mensaje de la prueba de humo (`FAIL`).
- **`cd`**: un aviso azul "Faltan secretos de Artifactory" no es un error.
  `unauthorized` al subir: revise usuario, token y `ARTIFACTORY_REPOSITORY`.
- **`deploy`**: al fallar un `rollout status`, el flujo imprime el estado de los
  pods. `ImagePullBackOff` indica etiqueta inexistente o `artifactory-pull`
  caducado (vuelva a ejecutar `bootstrap.sh` con el token nuevo).

## Decisiones

- Los pasos se fijan por versión mayor (`@v7`); en producción conviene fijarlos
  por SHA del commit.
- Los secretos de despliegue viven en el entorno `ec2`, restringido a `main` y
  con revisor obligatorio; `deploy.yml` además rechaza otras referencias.
- La llave del servidor SSH (`EC2_HOST_KEY`) se fija en lugar de la IP: la IP
  cambia en cada encendido, la llave no.
- El despliegue por SSH exige el puerto 22 abierto; ver `docs/ec2.md` y su
  alternativa (SSM con OIDC).
- `cd.yml` publica solo desde `main` para cuidar el almacenamiento gratuito.
- `cd.yml` solo actúa si la ejecución del CI viene de este mismo repositorio
  (`head_repository.full_name == github.repository`): defensa adicional contra
  una ejecución originada en un fork.
- **El grupo de concurrencia de CD conserva solo la ejecución pendiente más
  reciente.** Con pushes muy seguidos, un commit intermedio puede quedar sin
  publicar (GitHub descarta las pendientes antiguas). Por eso despliegue **solo
  etiquetas que una ejecución exitosa de CD haya publicado**: compruébelo en
  *Actions > CD* o en Artifactory antes de lanzar *Deploy EC2*.
