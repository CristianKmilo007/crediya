# Despliegue en AWS EC2 (paso a paso)

Esta guía lleva CrediYa a una instancia **EC2** con **k3s** (Kubernetes ligero).
Todo lo que se hace en la consola de AWS lo hace usted con su propia cuenta; el
despliegue no usa claves de acceso de AWS, solo SSH. Reserve unos 45 minutos la
primera vez.

Antes de empezar necesita: una cuenta de AWS (plan gratuito), el repositorio en
GitHub y las imágenes publicadas en GitHub Container Registry y hechas públicas
(ver `docs/ghcr.md`). Las imágenes son públicas, así que la instancia las descarga
sin credenciales de registro.

> **Costo.** El plan gratuito da créditos (US$100 hasta el 17/06/2027). Una
> instancia encendida gasta créditos cada hora. **Apáguela al terminar cada
> demostración** (paso 9) y **nunca pulse "Upgrade plan"** si no quiere pasar a un
> plan de pago.

## 1. Región

En la consola de AWS (arriba a la derecha) elija una región cercana, por ejemplo
**N. Virginia (us-east-1)** u **Ohio (us-east-2)**. Use siempre la misma: las
instancias, llaves y grupos de seguridad son propios de cada región.

## 2. Lanzar la instancia

EC2 > **Launch instance** y complete:

| Campo | Valor |
|---|---|
| Name | `crediya` |
| AMI | **Ubuntu Server 24.04 LTS**, arquitectura **64-bit (x86)** |
| Instance type | **m7i-flex.large** (2 vCPU, 8 GB; apta para el plan gratuito) |
| Key pair | Cree uno nuevo (paso 3) |
| Network settings | Grupo de seguridad nuevo (paso 4) |
| Storage | **20 GiB**, tipo **gp3** |

Si `m7i-flex.large` no aparece como apta para el plan gratuito en su región,
elija otra región.

## 3. Par de llaves (key pair)

1. En *Key pair* pulse **Create new key pair**: nombre `crediya`, tipo **RSA**,
   formato **.pem**.
2. Se descarga `crediya.pem`. **Solo se descarga una vez**: guárdelo en una
   carpeta suya (por ejemplo `C:\Users\<usuario>\.ssh\crediya.pem`). Es la
   llave privada: no la comparta ni la suba a Git.
3. En **Windows**, OpenSSH rechaza una llave que otros usuarios puedan leer.
   Restrinja los permisos en PowerShell (cambie la ruta):

   ```powershell
   $llave = "$env:USERPROFILE\.ssh\crediya.pem"
   icacls $llave /inheritance:r
   icacls $llave /grant:r "$($env:USERNAME):(R)"
   ```

## 4. Grupo de seguridad (firewall)

| Puerto | Origen | Para qué |
|---|---|---|
| **22** (SSH) | Ver la nota | Conectarse y que GitHub despliegue |
| **80** (HTTP) | **My IP** | Abrir la aplicación desde su equipo. Para compartirla use el link con https (paso 10), no abra este puerto |

**Nota sobre el puerto 22.** SSH acepta solo llave (sin contraseña). Los
runners de GitHub no tienen IP fija, así que **el puerto 22 debe abrirse durante
cada despliegue**. El paso *Esperar a que SSH responda* muestra la IP del runner y
espera unos 5 minutos: agregue una regla solo para esa IP (`<IP>/32`) en EC2 >
Security Groups > Edit inbound rules, y quítela al terminar. El resto del tiempo
deje el puerto restringido a **My IP**. La alternativa de producción es
**AWS Systems Manager (SSM) Run Command con OIDC de GitHub**: no abre ningún
puerto, pero exige configurar roles de IAM y queda fuera de esta demostración.

## 5. Conectarse y preparar la instancia

Cuando el estado sea *Running*, copie la **IPv4 pública** de la instancia. En
PowerShell:

```powershell
ssh -i $env:USERPROFILE\.ssh\crediya.pem ubuntu@<IP-publica>
```

La primera vez responda `yes` a la huella. Salga con `exit` y copie el script:

```powershell
scp -i $env:USERPROFILE\.ssh\crediya.pem infra\ec2\bootstrap.sh ubuntu@<IP-publica>:~
ssh -i $env:USERPROFILE\.ssh\crediya.pem ubuntu@<IP-publica>
sudo bash bootstrap.sh
```

El script no pide credenciales de registro: las imágenes son públicas en GHCR.
Instala k3s `v1.36.8+k3s1`, configura Traefik para conservar la IP del cliente y crea el
namespace y el Secret `crediya-secrets`. Genera al azar las claves de PostgreSQL y
RabbitMQ y la clave JWT. Es seguro ejecutarlo otra vez: si ese Secret ya existe, no
lo reemplaza.

**Al terminar, el script imprime la llave pública del servidor SSH** (una línea
`ssh-ed25519 AAAA…`) y su huella. Copie la línea: es el valor del secreto
`EC2_HOST_KEY` (paso 6). Si la perdió, vuelva a obtenerla en la instancia con
`awk '{print $1, $2}' /etc/ssh/ssh_host_ed25519_key.pub`.

La llave del servidor vive en el disco raíz: **sobrevive a apagar y encender la
instancia, aunque la IP pública cambie**. Por eso se fija la llave y no la IP.
Para estar seguro de que la copió de su instancia y no de otra máquina, compare la
huella (`ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`) con la que aparece en
*EC2 > Instances > Actions > Monitor and troubleshoot > Get system log*, en las
líneas que empiezan por `ssh-ed25519` (sección SSH HOST KEY FINGERPRINTS).

Para volver a mirar un valor generado (opcional):

```bash
kubectl -n crediya get secret crediya-secrets -o jsonpath='{.data.DB_USER}' | base64 -d; echo
```

## 6. Secretos y variables en GitHub

Los datos del despliegue (llave SSH, llave del servidor, host y usuario) **no** van
en los secretos del repositorio sino en un **entorno** de GitHub llamado `ec2`.
Así ninguna otra rama ni flujo puede leerlos.

**6.1. Cree el entorno.** *Settings > Environments > New environment*, nombre `ec2`:

- **Required reviewers**: agréguese. Cada despliegue pedirá su aprobación.
- **Deployment branches and tags**: elija *Selected branches and tags* y agregue la
  regla `main`. Ninguna otra rama podrá usar el entorno.

> **Plan de GitHub y repositorios privados.** Según la documentación de GitHub
> (*Managing environments for deployment*, consultada el 19/12/2026): los entornos
> están disponibles en repositorios **públicos** con cualquier plan, incluido
> Free; en repositorios **privados** solo con GitHub Pro (cuenta personal) o Team
> (organización). Si el repositorio pasa de público a privado, las reglas de
> protección y los secretos del entorno **se ignoran** hasta que vuelva a ser
> público. Esa página no detalla por separado la disponibilidad de revisores
> obligatorios y de la política de ramas; revise la página vigente antes de contar
> con ellos en un repositorio privado.
>
> **Recomendación: repositorio público.** Aquí no hay ningún secreto en Git (los
> valores viven en Actions y en el entorno `ec2`), así que publicar
> el código no expone nada. A cambio: los entornos y su protección funcionan con el
> plan gratuito; según la documentación de GitHub, los runners estándar de un
> repositorio público son más grandes (`ubuntu-latest`: 4 vCPU y 16 GB, frente a
> 2 vCPU y 8 GB en uno privado) y su uso es gratuito, sin descontar del cupo
> incluido (el plan Free trae US$ 12 al mes de cómputo para repositorios privados).
> Fuentes: *About billing for GitHub Actions* y *GitHub-hosted runners reference*,
> en docs.github.com.

**6.2. Secretos y variables del entorno `ec2`** (en la misma pantalla del entorno):

| Tipo | Nombre | Valor |
|---|---|---|
| Secret | `EC2_SSH_KEY` | Todo el contenido de `crediya.pem`, con las líneas `BEGIN` y `END` |
| Secret | `EC2_HOST_KEY` | La línea `ssh-ed25519 AAAA…` que imprimió `bootstrap.sh` (opcional, muy recomendado: sin ella el flujo confía en la primera llave que vea) |
| Secret | `OPENPAY_MERCHANT_ID` | Identificador del comercio en Openpay |
| Secret | `OPENPAY_PRIVATE_KEY` | Llave privada de Openpay (`sk_…`) |
| Secret | `OPENPAY_PUBLIC_KEY` | Llave pública (`pk_…`); sin ella no se pueden guardar tarjetas |
| Variable | `EC2_HOST` | La IP pública (cambia en cada encendido; ver paso 9) |
| Variable | `EC2_USER` | `ubuntu` (es el valor por defecto) |

Las tres llaves de Openpay se pueden copiar del archivo `.env` con un solo comando:
vea [`pagos-openpay.md`](pagos-openpay.md), "Kubernetes". Sin las dos primeras, el
flujo se detiene antes de tocar la instancia.

**6.3. Registro de imágenes.** No hay secretos de repositorio que crear: `cd.yml`
publica con el `GITHUB_TOKEN` y la instancia descarga imágenes públicas. Solo
falta que, tras la primera ejecución de CD en `main`, usted haga públicos los
cuatro paquetes en GHCR; ver `docs/ghcr.md`.

El flujo *Deploy EC2* rechaza cualquier referencia que no sea `refs/heads/main`.
Si no existe `EC2_HOST_KEY`, usa `ssh-keyscan` y muestra un aviso: es la
confianza en el primer uso, que no detecta una suplantación.

## 7. Publicar las imágenes y desplegar

1. Haga push a `main`: el flujo **CD** (`cd.yml`) construye y publica las cuatro
   imágenes. Anote la etiqueta: son los 7 primeros caracteres del commit.
2. *Actions > Deploy EC2 > Run workflow*: escriba la etiqueta (y el host si
   `EC2_HOST` está vacío o cambió). Apruebe el entorno cuando se lo pida. El flujo
   espera unos 5 minutos a que SSH responda: es el momento de permitir la IP del
   runner en el puerto 22 (paso 4).
3. El flujo aplica los manifiestos por SSH y espera a que cada pieza esté lista
   (hasta 5 minutos por pieza; la primera vez la JVM tarda).

**Dejar la demo en cero.** Al lanzar el flujo, marque *Borrar todos los datos de la
demo antes de instalar* (`reiniciar_datos`). Borra las solicitudes, los créditos, los
pagos, las notificaciones y las colas, y **no se puede deshacer**. Los usuarios no
cambian, porque están en el código, y las tarjetas guardadas siguen, porque las guarda
Openpay. La aplicación deja de responder unos minutos mientras se crea todo de nuevo.

## 8. Verificar

- Abra `http://<IP-publica>/` en el navegador (ingrese como `cliente1`; los
  usuarios de demostración están en el README).
- Corra la prueba de humo desde su equipo:

  ```powershell
  powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1 -BaseUrl http://<IP-publica>
  ```

- **IP del cliente.** En la instancia: `kubectl -n crediya logs deploy/web`. La
  dirección de cada petición debe ser la de su equipo, no una `10.42.x.x`. Si ve
  `10.42.x.x`, Traefik no está conservando la IP (revise
  `/var/lib/rancher/k3s/server/manifests/traefik-config.yaml`) y todos los
  visitantes comparten un solo cupo de simulaciones.
- Si un pod no arranca: `kubectl -n crediya get pods` y
  `kubectl -n crediya describe pod <nombre>`. `ImagePullBackOff` suele ser un
  token o una etiqueta incorrectos; `CreateContainerConfigError`, un Secret que falta.

## 9. Apagar y volver a encender

- **Al terminar cada demostración**: EC2 > Instances > *Instance state* >
  **Stop instance**. Detenida no cobra cómputo (el disco de 20 GB sí gasta una
  fracción mínima). No use *Terminate*: borraría la instancia y sus datos.
- **La IP pública cambia en cada encendido.** Actualice la variable `EC2_HOST`
  (del entorno `ec2`) o escriba el host al lanzar *Deploy EC2*. El secreto
  `EC2_HOST_KEY` no cambia: la llave del servidor persiste. El link con https
  (paso 10) tampoco cambia, porque usa la IP privada.
- Tras encender, k3s arranca solo y los pods vuelven con sus datos. Si no tuvo
  que cambiar de imágenes, no hace falta volver a desplegar.
- Cierre el puerto 22 a **My IP** cuando no despliegue.
- **Nunca pulse "Upgrade plan"** y revise de vez en cuando *Billing > Credits*.
- Para cambiar las claves de PostgreSQL o RabbitMQ después del primer arranque,
  lea la advertencia de `infra/k8s/README.md`: no basta con cambiar el Secret.

## 10. Link público con https

La IP pública cambia en cada encendido y abre sin https, así que no sirve para
compartir la aplicación. La plantilla de CloudFormation
[`infra/ec2/enlace-https.yaml`](../infra/ec2/enlace-https.yaml) crea una dirección
fija, `https://<id>.execute-api.us-east-1.amazonaws.com`, que llega a la instancia
por la red privada de AWS. El puerto 80 no se abre a internet.

1. En *EC2 > Instances* seleccione la instancia y copie estos datos: *VPC ID*,
   *Subnet ID* y *Private IPv4 address* (pestaña *Networking*), y el grupo de
   seguridad (pestaña *Security*).
2. En *CloudFormation > Create stack > With new resources* elija *Upload a template
   file* y suba `infra/ec2/enlace-https.yaml`.
3. Escriba el nombre `crediya-enlace`, complete los cuatro datos y avance hasta
   *Submit*. Tarda unos 3 minutos.
4. La dirección aparece en la pestaña *Outputs*, en `Link`.
5. Póngala en `PAGOS_URL_RETORNO`, en `infra/k8s/overlays/ec2/kustomization.yaml`:
   es adonde Openpay devuelve al cliente después de pagar.

Qué debe saber:

- **Responde solo con la instancia encendida.** Apagada, muestra `Service
  Unavailable`. Al encenderla, espere unos 3 minutos a que arranquen los servicios.
- **No cambia** al apagar y encender. Cambia si borra la pila de CloudFormation.
- **Costo:** US$1 por millón de peticiones y US$0,10 al mes. El link acepta 20
  peticiones por segundo en promedio, para que un abuso no gaste el crédito.
- **Límite conocido:** la instancia ve a todos los visitantes del link con la misma
  IP, así que comparten el cupo de 120 simulaciones por minuto.
- **Para quitarlo:** *CloudFormation > crediya-enlace > Delete*. También quita la
  regla que agregó al grupo de seguridad de la instancia.
