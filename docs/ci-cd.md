# CI/CD con GitHub Actions

Tres flujos en `.github/workflows/`. La idea: **CI** revisa cada cambio, **CD**
publica las imágenes cuando el cambio llega a `main`, y el **despliegue** a EC2 es
una decisión manual.

```text
push / pull request ──► CI (ci.yml) ──► ¿verde?
push a main ─────────► CD (cd.yml)  ──► imágenes en Artifactory (etiqueta = SHA corto)
usted, a mano ───────► Deploy EC2 (deploy.yml, etiqueta) ──► k3s en la instancia
```

## Qué hace cada flujo

| Flujo | Cuándo corre | Qué hace |
|---|---|---|
| `ci.yml` | Cada push y cada pull request | `servicios`: `./mvnw verify` de cada servicio (unitarias + integración con Testcontainers). `frontend`: `npm ci`, `npm test`, `npm run build`. `infra`: valida Compose, renderiza los dos overlays de Kubernetes, compara las dos copias del SQL, `shellcheck` y la sintaxis de PowerShell. `e2e`: levanta la pila con Compose y corre la prueba de humo. |
| `cd.yml` | Push a `main` y a mano | Si hay secretos de Artifactory, construye y publica `solicitudes`, `cartera`, `notificaciones` y `web` con el SHA corto como etiqueta. Si no, termina bien con un aviso. |
| `deploy.yml` | Solo a mano | Fija las imágenes del overlay `ec2`, renderiza, aplica por SSH y espera el despliegue de los 4 Deployments y los 3 StatefulSets. Usa el entorno `ec2`. |

El CI no necesita secretos: las pruebas reciben su clave JWT desde el `pom.xml`
y el trabajo `e2e` genera una al azar (no existe `.env` en CI).

## Secretos y variables

| Nombre | Tipo | Quién lo usa | Obligatorio |
|---|---|---|---|
| `ARTIFACTORY_REGISTRY` | Secret | cd, deploy | Para publicar y desplegar |
| `ARTIFACTORY_USER` | Secret | cd, ci (espejo) | Para publicar |
| `ARTIFACTORY_TOKEN` | Secret | cd, ci (espejo) | Para publicar |
| `EC2_SSH_KEY` | Secret | deploy | Para desplegar |
| `EC2_KNOWN_HOSTS` | Secret | deploy | No (recomendado) |
| `ARTIFACTORY_REPOSITORY` | Variable | cd, deploy | No (`crediya-docker`) |
| `ARTIFACTORY_MAVEN_URL` | Variable | ci | No (espejo de Maven) |
| `EC2_HOST` | Variable | deploy | No (también es una entrada) |
| `EC2_USER` | Variable | deploy | No (`ubuntu`) |

Cómo obtenerlos: `docs/artifactory.md` y `docs/ec2.md`.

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
- El despliegue por SSH exige el puerto 22 abierto; ver `docs/ec2.md` y su
  alternativa (SSM con OIDC).
- `cd.yml` publica solo desde `main` para cuidar el almacenamiento gratuito.
