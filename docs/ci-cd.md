# CI/CD con GitHub Actions

Tres flujos en `.github/workflows/`. La idea: **CI** revisa cada cambio, **CD**
publica las imágenes cuando el cambio llega a `main`, y el **despliegue** a EC2 es
una decisión manual.

```text
push / pull request de un fork ──► CI (ci.yml) ──► ¿verde?
CI verde en un push a main ───────► CD (cd.yml)  ──► imágenes en GHCR (etiqueta = SHA corto)
usted, a mano, desde main ────────► Deploy EC2 (deploy.yml, etiqueta) ──► k3s en la instancia
```

## Qué hace cada flujo

| Flujo | Cuándo corre | Qué hace |
|---|---|---|
| `ci.yml` | Cada push y cada pull request **de un fork**. Un pull request de una rama del mismo repositorio se omite: el push de esa rama ya lo cubre | `servicios`: `./mvnw verify` de cada servicio (unitarias + integración con Testcontainers). `frontend`: `npm ci`, `npm test`, `npm run build`. `infra`: valida Compose, renderiza los dos overlays de Kubernetes, compara las dos copias del SQL, `shellcheck` y la sintaxis de PowerShell. `e2e`: levanta la pila con Compose y corre la prueba de humo. |
| `cd.yml` | Al terminar el CI en verde de un push a `main` (`workflow_run`), y a mano solo desde `main` | Construye el commit que probó el CI y publica `solicitudes`, `cartera`, `notificaciones` y `web` en `ghcr.io/<propietario>/<repositorio>/<nombre>` con el SHA corto como etiqueta. Se autentica con `GITHUB_TOKEN` (`packages: write` solo en el trabajo que publica); no necesita secretos propios. |
| `deploy.yml` | Solo a mano, solo desde `main` | Fija las imágenes del overlay `ec2`, renderiza, guarda las llaves de Openpay en el cluster, aplica por SSH y espera el despliegue de los 4 Deployments y los 3 StatefulSets. Si se marca `reiniciar_datos`, antes borra los datos de la demo (`docs/ec2.md`, paso 7). Usa el entorno `ec2` (secretos propios, solo `main`, revisor obligatorio). |

**Importante:** GitHub solo dispara un `workflow_run` cuando el archivo del flujo
(`cd.yml`) ya está en la rama por defecto. Mientras `cd.yml` no esté en `main`,
CD no se ejecuta solo (sí se puede lanzar a mano desde `main`).

El CI no necesita secretos: las pruebas reciben su clave JWT desde el `pom.xml`
y el trabajo `e2e` genera una al azar (no existe `.env` en CI). Maven descarga
las dependencias de Maven Central.

**Un paquete nuevo de GHCR nace privado.** Tras la primera ejecución de CD en
`main`, hágalo público una vez por imagen desde la web de GitHub (vea
`docs/ghcr.md`); mientras tanto, `deploy.yml` se detiene con un error claro.

## Secretos y variables

| Nombre | Dónde | Tipo | Quién lo usa | Obligatorio |
|---|---|---|---|---|
| `EC2_SSH_KEY` | Entorno `ec2` | Secret | deploy | Para desplegar |
| `EC2_HOST_KEY` | Entorno `ec2` | Secret | deploy | No (muy recomendado) |
| `OPENPAY_MERCHANT_ID` | Entorno `ec2` | Secret | deploy | Para desplegar |
| `OPENPAY_PRIVATE_KEY` | Entorno `ec2` | Secret | deploy | Para desplegar |
| `OPENPAY_PUBLIC_KEY` | Entorno `ec2` | Secret | deploy | No (sin ella no se guardan tarjetas) |
| `EC2_HOST` | Entorno `ec2` | Variable | deploy | No (también es una entrada) |
| `EC2_USER` | Entorno `ec2` | Variable | deploy | No (`ubuntu`) |

El registro (GHCR) no necesita secretos ni variables: cd usa el `GITHUB_TOKEN`
que GitHub entrega a cada ejecución, y deploy descarga imágenes públicas sin
credenciales (`docs/ghcr.md`). Cómo obtener los de EC2: `docs/ec2.md`.

### Quién puede leer los secretos del repositorio

**Cualquier colaborador con permiso de escritura puede leer los secretos del
repositorio**: basta con que suba una rama con un flujo que los imprima o los
envíe fuera; ese flujo corre en su rama con los secretos, diga lo que diga
`main`. Solo los **secretos de entorno con una política de ramas** (el entorno `ec2`
restringido a `main`) quedan protegidos de eso. Consecuencias aquí:

- Publicar en GHCR no usa ningún secreto del repositorio: el `GITHUB_TOKEN` es
  temporal (dura lo que la ejecución) y `packages: write` se concede solo al
  trabajo que publica. No queda ningún token de larga duración que pueda
  filtrarse.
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
- **`cd`**: `denied` o `permission_denied` al subir: revise que el trabajo
  declare `packages: write` y que el paquete no pertenezca a otro repositorio.
  Si la publicación sale bien pero `deploy` no encuentra la imagen, el paquete
  sigue privado: vea `docs/ghcr.md`.
- **`deploy`**: el paso *Comprobar que las imágenes son públicas* falla si una
  imagen no existe con esa etiqueta o si su paquete sigue privado (vea
  `docs/ghcr.md`). Al fallar un `rollout status`, el flujo imprime el estado de
  los pods; `ImagePullBackOff` indica una etiqueta inexistente.
- **`e2e` o `cd`, al construir una imagen**: `wget: Failed to fetch https://repo.maven.apache.org/.../apache-maven-...`
  significa que Maven Central rechazó por un instante la descarga de Maven que
  hace `mvnw`. Los Dockerfiles ya la reintentan 5 veces (esperan 15, 30, 45 y
  60 s). Si aun así falla, vuelva a ejecutar el trabajo con *Re-run failed jobs*
  de GitHub.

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
  *Actions > CD* o en los paquetes de GitHub antes de lanzar *Deploy EC2*.
