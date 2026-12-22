# CrediYa en Kubernetes

Manifiestos de Kubernetes con **kustomize**: una base común y dos overlays
(variantes por entorno).

| Overlay | Dónde corre | Cómo se entra | Imágenes |
|---|---|---|---|
| `overlays/local` | Kubernetes de Docker Desktop | <http://localhost:30080> (NodePort) | `crediya/<nombre>:local`, las que construye Compose |
| `overlays/ec2` | k3s en una instancia EC2 | puerto 80 de la instancia, por un Ingress de Traefik; también por el link https ([`docs/ec2.md`](../../docs/ec2.md), paso 10) | GitHub Container Registry, paquetes públicos (`ghcr.io/cristiankmilo007/crediya/<nombre>`; `deploy.yml` pone la etiqueta) |

Todo vive en el namespace `crediya`. Dentro del cluster cada pieza se llama como
en Compose (`postgres`, `redis`, `rabbitmq`, `solicitudes`, `cartera`,
`notificaciones`, `web`).

> El overlay `ec2` se aplicó el 20/12/2026 a un k3s real (EC2, un nodo). El
> overlay `local` solo se ha renderizado con `kubectl kustomize`, sin aplicarlo
> a un cluster.

## Flujo local (Docker Desktop)

1. **Active Kubernetes** en Docker Desktop: *Settings → Kubernetes → Enable
   Kubernetes* (el modo `kubeadm` sirve) y espere a que el indicador quede en
   verde. Compruebe el contexto: `kubectl config current-context` debe mostrar
   `docker-desktop`. Los contenedores de Compose y el cluster consumen memoria a
   la vez: detenga antes la aplicación de Compose
   (`docker compose --profile app stop solicitudes cartera notificaciones web`).
2. **Construya las imágenes** con Compose (el cluster de Docker Desktop las ve
   sin subirlas a ningún registro):

   ```bash
   docker compose --profile app build
   ```

3. **Cree el namespace y el Secret.** Copie la plantilla, reemplace los valores
   (la clave JWT debe tener al menos 32 caracteres) y cree el Secret:

   ```bash
   kubectl apply -f infra/k8s/namespace.yaml
   cp infra/k8s/secrets.env.example infra/k8s/secrets.env   # edite los valores
   kubectl create secret generic crediya-secrets \
     --from-env-file=infra/k8s/secrets.env -n crediya
   ```

   `infra/k8s/secrets.env` lo ignora Git (`*.env`). Las claves son `DB_USER`,
   `DB_PASSWORD`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` y `JWT_SECRET`. Para los
   pagos con Openpay (opcionales, solo con `PAGOS_PASARELA=openpay`) se suman
   `OPENPAY_MERCHANT_ID` y `OPENPAY_PRIVATE_KEY`, y, para guardar tarjetas,
   `OPENPAY_PUBLIC_KEY` (opcional; el Deployment de cartera ya lee todo el Secret
   con `envFrom`, así que una clave que falte simplemente no se define); ver
   [`docs/pagos-openpay.md`](../../docs/pagos-openpay.md). Con Openpay, el cliente
   elige en su página de pago tarjeta, PSE o efectivo en tienda. Los plazos
   `PAGOS_VIGENCIA_INTENTO` (60 min) y `PAGOS_VIGENCIA_PAGO_EN_CURSO` (2 h) no
   están en el ConfigMap: rigen sus valores por defecto, y si los agrega,
   `PAGOS_VIGENCIA_PAGO_EN_CURSO` debe ser mayor que `PAGOS_VIGENCIA_INTENTO`.

   > **Cambiar las credenciales después del primer arranque.** PostgreSQL y
   > RabbitMQ aplican el usuario y la clave **solo cuando su carpeta de datos está
   > vacía** (primer arranque). Si cambia después `DB_USER`, `DB_PASSWORD`,
   > `RABBITMQ_USER` o `RABBITMQ_PASSWORD` en el Secret, los servicios usarán el
   > valor nuevo y el servidor seguirá con el viejo: no podrán conectarse. Hay dos
   > caminos: (1) borrar el volumen (`kubectl delete pvc datos-postgres-0
   > datos-rabbitmq-0 -n crediya`; **se pierden los datos**) y volver a crear el
   > pod; o (2) cambiar la clave dentro del servidor
   > (`ALTER USER ... PASSWORD ...` en PostgreSQL, `rabbitmqctl change_password ...`
   > en RabbitMQ) y después actualizar el Secret y reiniciar los servicios.
4. **Aplique los manifiestos y observe los pods:**

   ```bash
   kubectl apply -k infra/k8s/overlays/local
   kubectl get pods -n crediya -w
   ```

   Orden esperado: primero `postgres-0`, `redis-0` y `rabbitmq-0`; los
   servicios pasan por `Init:0/1` (esperan a la infraestructura) y luego quedan
   `1/1 Running`. La JVM tarda un minuto o más en estar lista. Si un pod queda
   en `CreateContainerConfigError`, falta el Secret del paso 3.
5. **Abra <http://localhost:30080>.**
6. **Ejecute la prueba de humo** contra el cluster:

   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1 -BaseUrl http://localhost:30080
   ```

7. **Limpie.**

   ```bash
   kubectl delete -k infra/k8s/overlays/local     # borra los objetos, NO los datos
   kubectl delete pvc --all -n crediya            # borra los volúmenes (bases de datos y colas)
   kubectl delete secret crediya-secrets -n crediya
   kubectl delete namespace crediya               # o todo de una vez: borra el namespace entero
   ```

   Los volúmenes de los StatefulSet (`datos-postgres-0`, `datos-redis-0`,
   `datos-rabbitmq-0`) no pertenecen a la kustomization: sobreviven a
   `kubectl delete -k` para no perder datos por accidente. Por la misma razón el
   namespace está fuera de ella.

Comandos útiles:

```bash
kubectl logs -n crediya deploy/solicitudes            # registro de un servicio
kubectl describe pod -n crediya <pod>                  # por qué un pod no arranca
kubectl port-forward -n crediya svc/rabbitmq 15672:15672   # consola de RabbitMQ
kubectl kustomize infra/k8s/overlays/local             # ver el YAML final sin aplicar
```

### Autoescalado en Docker Desktop (metrics-server)

El HorizontalPodAutoscaler de `solicitudes` lee el uso de CPU de *metrics-server*.
k3s lo trae instalado; Docker Desktop **no**. Sin él, `kubectl get hpa -n crediya`
muestra `<unknown>` y no escala (el resto funciona igual). Para probarlo en local,
instale metrics-server y, como el certificado del nodo de Docker Desktop no es
válido, agregue el argumento `--kubelet-insecure-tls` a su Deployment
(solo para desarrollo local):

```bash
kubectl apply -f https://github.com/kubernetes-sigs/metrics-server/releases/latest/download/components.yaml
kubectl patch deployment metrics-server -n kube-system --type=json \
  -p '[{"op":"add","path":"/spec/template/spec/containers/0/args/-","value":"--kubelet-insecure-tls"}]'
```

## EC2 (k3s)

El despliegue en EC2 está automatizado: `infra/ec2/bootstrap.sh` prepara la
instancia una vez, el flujo `.github/workflows/deploy.yml` aplica este overlay
con las imágenes publicadas por `cd.yml`, y `docs/ec2.md` explica todo paso a
paso. Lo que lleva este overlay:

- `images:` con `ghcr.io/cristiankmilo007/crediya/<nombre>` y la etiqueta `latest`
  solo como relleno: CD no la publica. Antes de aplicar, `deploy.yml` fija la
  etiqueta real con
  `kustomize edit set image crediya/solicitudes=ghcr.io/<propietario>/crediya/solicitudes:<sha>`
  (y lo mismo para las otras tres).
- No hay `imagePullSecrets`: las imágenes de GHCR son públicas y se descargan sin
  credenciales (vea `docs/ghcr.md`).
- `ingress.yaml`: Ingress con `ingressClassName: traefik`, ruta `/` hacia
  `web:8080`.
- `CREDIYA_REAL_IP_FROM=10.42.0.0/16` (rango de pods de k3s): nginx acepta
  `X-Forwarded-For` solo de Traefik. Para que Traefik vea la IP real del
  cliente, el Service de Traefik debe tener `externalTrafficPolicy: Local`
  (lo configura el script de arranque con un `HelmChartConfig`).
- `SIMULACION_LIMITE_POR_MINUTO=120`: si el balanceador de k3s ocultara las IP
  de los clientes, todos compartirían un solo cupo de 30 por minuto.
- `PAGOS_PASARELA=openpay`: las cuotas se pagan con Openpay en modo de pruebas.
- `PAGOS_URL_RETORNO`: el link público con https, adonde Openpay devuelve al
  cliente después de pagar.

Lo que el despliegue debe crear antes de `kubectl apply -k infra/k8s/overlays/ec2`:
el namespace (`infra/k8s/namespace.yaml`) y `crediya-secrets`.
Sin ellos los pods quedan en `CreateContainerConfigError` o `ImagePullBackOff`.

## Cómo está armado

Estos conceptos tienen un equivalente en lo que ya conoce de NestJS y React:

| Concepto | Qué hace aquí |
|---|---|
| **Deployment** | Mantiene los pods de `solicitudes`, `cartera`, `notificaciones` y `web`. `RollingUpdate` con `maxUnavailable: 0` y `maxSurge: 1`: una versión nueva solo reemplaza a la vieja cuando ya está lista. |
| **StatefulSet** | `postgres`, `redis` y `rabbitmq`: una réplica con identidad y volumen propio (`volumeClaimTemplates`). |
| **Service (ClusterIP)** | Nombre estable dentro del cluster; reemplaza a los nombres de contenedor de Compose. |
| **ConfigMap** | `crediya-config` (hosts, puertos, `SERVER_FORWARD_HEADERS_STRATEGY=native`, límite de simulaciones) y `postgres-init` (el SQL que crea las tres bases). Se generan con `configMapGenerator`, que agrega un hash al nombre: si cambia un valor, los pods se reinician con él. |
| **Secret** | `crediya-secrets`: se referencia, nunca se genera ni se versiona. |
| **Sondas** | `startupProbe` (da tiempo a la JVM: hasta 5 minutos), `readinessProbe` (¿recibe tráfico?) y `livenessProbe` (¿hay que reiniciarlo?), sobre `/actuator/health/{liveness,readiness}`; en `web`, sobre `/healthz`. |
| **initContainer** | Cada servicio espera a PostgreSQL, RabbitMQ y (si la usa) Redis con un bucle `bash` sobre `/dev/tcp`, reutilizando su propia imagen. Evita reinicios en bucle mientras arranca la infraestructura. |
| **HPA** | `solicitudes`: de 1 a 3 réplicas con CPU al 70 %. Su Deployment no fija `replicas`. |
| **enableServiceLinks: false** | Sin esto Kubernetes inyecta `REDIS_PORT=tcp://...` y `RABBITMQ_PORT=tcp://...` en cada pod y pisan los números de puerto que espera la aplicación. |
| **Recursos** | Pensados para un nodo de 2 vCPU y 8 GB que también corre los pods de k3s. Servicios: 150m de CPU y 512Mi solicitados, 1Gi de límite de memoria (la JVM usa el 60 % como heap; el resto es metaspace, hilos y buffers), sin límite de CPU (la JVM la usa al arrancar). La suma de lo solicitado deja espacio para un pod extra en una actualización y dos réplicas más de `solicitudes`. |

### nginx como plantilla

La imagen `web` genera su configuración al arrancar (mecanismo de plantillas de
la imagen oficial de nginx): `frontend/nginx/default.conf.template` pasa por
`envsubst`. Por eso el mismo contenedor sirve en Compose y en Kubernetes:

- El DNS sale de `/etc/resolv.conf` (`127.0.0.11` en Compose, CoreDNS en
  Kubernetes).
- Los servicios son variables `CREDIYA_*_UPSTREAM`. En Kubernetes llevan el
  nombre completo (`solicitudes.crediya.svc.cluster.local:8081`), porque el
  resolutor de nginx ignora los dominios de búsqueda.
- `CREDIYA_REAL_IP_FROM` limita de qué proxies se acepta `X-Forwarded-For`.

### Seguridad

- `solicitudes`, `cartera`, `notificaciones` y `web`: `runAsNonRoot`, usuario
  numérico (10001 en los servicios, 101 en nginx), sin escalada de privilegios,
  sin capacidades (`drop: [ALL]`) y perfil `seccomp` `RuntimeDefault`.
- `postgres`, `redis` y `rabbitmq` **mantienen el usuario de su imagen**: sus
  entrypoints arrancan como root para ajustar permisos del volumen y bajan
  de privilegios con `gosu` o `su-exec`, y eso exige capacidades que `drop: [ALL]`
  quitaría. Por eso `redis` usa `args` y no `command`: así se conserva el
  entrypoint de la imagen, que baja al usuario `redis` antes de ejecutar
  `redis-server` (con `command` el servidor correría como root).
- Las sondas de `postgres` usan `pg_isready -h 127.0.0.1` (TCP): el servidor
  temporal del entrypoint solo escucha en el socket Unix, así que el pod no se
  marca listo mientras corren los scripts de inicio.
- No cambie las etiquetas de `labels:` en `base/kustomization.yaml` después del
  primer `apply`: llegan a los `volumeClaimTemplates`, que son inmutables.

## Limitaciones (aceptadas en la demostración)

- **Sin TLS en el cluster**: el Ingress sirve HTTP plano. El link de API Gateway
  da HTTPS al visitante, pero llega a la instancia en HTTP por la red privada.
  En producción, certificados con cert-manager o un balanceador con HTTPS.
- **Sin NetworkPolicies**: cualquier pod del cluster puede hablar con
  cualquier otro.
- **Sin `readOnlyRootFilesystem`**: Tomcat, la JVM y nginx escriben en el
  sistema de archivos del contenedor; habría que montar volúmenes `emptyDir`.
  Es la siguiente mejora de seguridad.
- **Bases de datos dentro del cluster**, de una sola réplica y sin copias de
  seguridad: una alternativa son servicios administrados (RDS, ElastiCache,
  Amazon MQ), omitidos por costo.
- Un solo nodo: el HPA agrega réplicas, pero no hay alta disponibilidad.

## Qué hace cada archivo

| Archivo | Para qué sirve |
|---|---|
| `namespace.yaml` | Crea el namespace `crediya`. Se aplica aparte, fuera de kustomize. |
| `secrets.env.example` | Plantilla de las cinco claves del Secret (el real, `secrets.env`, lo ignora Git). |
| `base/kustomization.yaml` | Une los recursos, pone el namespace y las etiquetas, y genera los ConfigMap. |
| `base/postgres.yaml`, `redis.yaml`, `rabbitmq.yaml` | StatefulSet y Service de cada pieza de infraestructura. |
| `base/solicitudes.yaml`, `cartera.yaml`, `notificaciones.yaml` | Deployment y Service de cada servicio (el de solicitudes incluye el HPA). |
| `base/web.yaml` | Deployment y Service del nginx con la aplicación Angular. |
| `base/init/01-crear-bases.sql` | Copia de `infra/docker/postgres/init/01-crear-bases.sql` (kustomize solo lee archivos de su carpeta); crea las tres bases la primera vez. |
| `overlays/local/kustomization.yaml` | Imágenes `:local` y NodePort 30080. |
| `overlays/ec2/kustomization.yaml` | Imágenes de GHCR, límite de simulaciones, rango de proxies de confianza y pago con Openpay. |
| `overlays/ec2/ingress.yaml` | Ingress de Traefik hacia `web`. |
