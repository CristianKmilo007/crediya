# GitHub Container Registry (registro de imágenes)

CrediYa publica sus cuatro imágenes de Docker en **GitHub Container Registry**
(GHCR, `ghcr.io`) y la instancia EC2 las descarga de allí. No hay cuentas ni
tokens que crear: el flujo se autentica con el `GITHUB_TOKEN` que GitHub entrega
a cada ejecución. Solo queda un paso manual, que se hace una vez: hacer públicos
los paquetes (ver más abajo).

## 1. Para qué sirve aquí

El CI prueba el código, pero Kubernetes necesita imágenes ya construidas. El
registro es el punto de encuentro entre los dos flujos:

- `cd.yml` construye las imágenes y las **sube** al registro.
- `deploy.yml` le dice a la instancia EC2 qué etiqueta **descargar** de allí.

## 2. Cómo publica `cd.yml`

Las imágenes tienen este nombre (todo en minúsculas, porque GHCR no admite
mayúsculas; el repositorio `CristianKmilo007/crediya` pasa a ser
`cristiankmilo007/crediya`):

```text
ghcr.io/cristiankmilo007/crediya/<nombre>:<etiqueta>
```

| Imagen | Se construye desde |
|---|---|
| `solicitudes` | `services/solicitudes` |
| `cartera` | `services/cartera` |
| `notificaciones` | `services/notificaciones` |
| `web` | `frontend` |

- **Etiqueta**: los 7 primeros caracteres del SHA del commit (SHA corto). Nunca
  se usa `latest`.
- **Cuándo corre**: al terminar el CI en verde de un push a `main`, o a mano desde
  *Actions > CD > Run workflow* sobre `main`. Los pull requests y las demás ramas
  no publican nada.
- **Autenticación**: `docker/login-action` con `github.actor` y
  `secrets.GITHUB_TOKEN`. El trabajo que publica declara `packages: write` (el
  resto del flujo solo tiene `contents: read`). No hay secretos que configurar.
- **Vínculo con el repositorio**: la etiqueta OCI `org.opencontainers.image.source`
  (la agrega `docker/metadata-action`) enlaza cada paquete con este repositorio.
- **Resumen**: cada ejecución anota en su resumen la imagen publicada.

## 3. Hacer públicos los cuatro paquetes (una sola vez)

Un paquete de contenedor **nuevo nace privado**, incluso si el repositorio es
público, y un flujo no puede cambiarlo. Tras la primera ejecución de CD en `main`
(después de cada nuevo paquete, que aquí son cuatro), haga esto en la web de
GitHub, una vez por cada imagen (`solicitudes`, `cartera`, `notificaciones` y
`web`):

1. Entre a su perfil de GitHub > pestaña **Packages**.
2. Abra el paquete (por ejemplo `crediya/solicitudes`).
3. **Package settings** (en la barra lateral).
4. Al final, en **Danger Zone** > **Change visibility** > **Public**. GitHub pide
   escribir el nombre del paquete para confirmar.

Un paquete público lo puede descargar cualquiera: no incluya secretos en una
imagen. Estas solo contienen el código del proyecto y sus dependencias.

Si no lo hace, `deploy.yml` se detiene antes de tocar la instancia, con un error
que dice que el paquete sigue privado o que la etiqueta no existe.

## 4. Descargas anónimas: la instancia no necesita credenciales

Los paquetes públicos se pueden descargar sin autenticarse. Por eso:

- `infra/ec2/bootstrap.sh` no pide usuario ni token de registro y no crea ningún
  `imagePullSecret`.
- El overlay `infra/k8s/overlays/ec2` no declara `imagePullSecrets`.
- `deploy.yml` verifica, antes de conectarse por SSH, que cada imagen se pueda
  descargar con `docker manifest inspect` **sin** iniciar sesión.

Para comprobarlo a mano desde cualquier máquina con Docker (sin `docker login`):

```bash
docker manifest inspect ghcr.io/cristiankmilo007/crediya/solicitudes:<etiqueta>
```

## 5. Límites y limpieza

Según la documentación de GitHub, los paquetes públicos son gratuitos, y el
almacenamiento y la transferencia del registro de contenedores son hoy gratuitos
(GitHub avisa antes de cambiar esa política; revise las páginas citadas abajo
antes de depender de ello). Cada publicación agrega cuatro imágenes (de 76 MB a
unos 180 MB comprimidas), y `cd.yml` publica en cada push a `main`.

Para borrar versiones viejas: perfil > **Packages** > el paquete > **Package
settings** > pestaña de versiones (**Versions**) > seleccione la etiqueta
antigua > **Delete**. Conserve siempre la etiqueta desplegada en la instancia.

## 6. Por qué GHCR y no Artifactory

- JFrog retiró el plan gratuito en la nube para cuentas nuevas: a diciembre de
  2026 solo ofrece una prueba de 14 días, y los planes de pago empiezan en
  US$ 50 al mes. Una demostración personal no justifica ese gasto.
- GHCR es gratuito para imágenes públicas y se autentica con el `GITHUB_TOKEN` de
  cada ejecución: **no hay secretos de larga duración** que guardar, rotar ni
  filtrar.
- En una empresa que use Artifactory, cambiar de registro es solo configuración:
  el servidor y las credenciales en `cd.yml` y `deploy.yml` (con secretos), más un
  `imagePullSecret` en Kubernetes porque allí las imágenes son privadas. La
  estructura del flujo no cambia.

## Referencias

- [Trabajar con el Container registry](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)
- [Control de acceso y visibilidad de paquetes](https://docs.github.com/en/packages/learn-github-packages/configuring-a-packages-access-control-and-visibility)
- [Facturación de GitHub Packages](https://docs.github.com/en/billing/concepts/product-billing/github-packages)
