#!/usr/bin/env bash
# =====================================================================
# Preparación de la instancia EC2 de CrediYa (se ejecuta UNA vez).
#
# Qué hace, en orden:
#   1. Configura Traefik (el Ingress que trae k3s) para que conserve la IP
#      real del cliente (externalTrafficPolicy: Local).
#   2. Instala k3s (un Kubernetes ligero de un solo nodo) en una versión fija.
#   3. Copia el kubeconfig al usuario de inicio de sesión, con permisos 600.
#   4. Crea en el cluster lo que el despliegue necesita y no debe versionarse:
#        - el namespace "crediya",
#        - el Secret "artifactory-pull" (para descargar las imágenes privadas),
#        - el Secret "crediya-secrets" (claves de la base, de RabbitMQ y JWT).
#
# Es idempotente: puede ejecutarse de nuevo sin romper nada. En particular,
# "crediya-secrets" NO se reemplaza si ya existe, porque PostgreSQL y RabbitMQ
# solo aplican su usuario y clave la primera vez que arrancan.
#
# Uso (desde la instancia, con sudo):
#   sudo bash bootstrap.sh
#
# Variables de entorno opcionales (si faltan, el script las pide o las genera):
#   K3S_VERSION           versión de k3s (por defecto v1.36.8+k3s1)
#   ARTIFACTORY_REGISTRY  servidor del registro, p. ej. miempresa.jfrog.io
#   ARTIFACTORY_USER      usuario de Artifactory
#   ARTIFACTORY_TOKEN     token de acceso (se pide sin mostrarlo en pantalla)
#   DB_USER, DB_PASSWORD, RABBITMQ_USER, RABBITMQ_PASSWORD, JWT_SECRET
#   Nota: si pasa secretos por variables con "sudo", use "sudo --preserve-env=..."
#   o, mejor, deje que el script los pida o los genere.
# Ningún secreto se imprime ni se pasa como argumento de un comando.
# =====================================================================
set -euo pipefail

# -- Comprobaciones previas -------------------------------------------
if [ "$(id -u)" -ne 0 ]; then
  echo "Ejecute este script con sudo: sudo bash bootstrap.sh" >&2
  exit 1
fi

K3S_VERSION="${K3S_VERSION:-v1.36.8+k3s1}"
# Usuario con el que se inicia sesión por SSH (sudo guarda su nombre en SUDO_USER).
LOGIN_USER="${SUDO_USER:-ubuntu}"
# "|| true": si el usuario no existe, getent falla y, con "pipefail", el script
# terminaría aquí sin mostrar el mensaje amable de abajo.
LOGIN_HOME="$(getent passwd "$LOGIN_USER" | cut -d: -f6 || true)"
if [ -z "$LOGIN_HOME" ]; then
  echo "No existe el usuario $LOGIN_USER." >&2
  exit 1
fi

# Archivos temporales con secretos: viven en un directorio privado (mktemp -d lo
# crea con modo 700), cada archivo se escribe con umask 077 (solo en un
# subshell, para que el resto del script, incluida la instalación de k3s, use
# el umask normal) y todo se borra siempre al terminar, también si falla.
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

# kubectl de k3s, con el kubeconfig del propio k3s (solo root lo puede leer).
kc() { KUBECONFIG=/etc/rancher/k3s/k3s.yaml k3s kubectl "$@"; }

# -- 1. Traefik con la IP real del cliente ----------------------------
# k3s despliega Traefik con Helm. Un HelmChartConfig con el mismo nombre
# cambia sus valores. Con externalTrafficPolicy: Local el tráfico entra al pod
# sin pasar por la traducción de direcciones del nodo y nginx ve la IP real del
# visitante (la usa el límite de simulaciones por IP). Se escribe ANTES de
# instalar k3s para que Traefik nazca ya configurado.
echo "==> Configurando Traefik"
mkdir -p /var/lib/rancher/k3s/server/manifests
cat > /var/lib/rancher/k3s/server/manifests/traefik-config.yaml <<'YAML'
apiVersion: helm.cattle.io/v1
kind: HelmChartConfig
metadata:
  name: traefik
  namespace: kube-system
spec:
  valuesContent: |-
    service:
      spec:
        externalTrafficPolicy: Local
YAML

# -- 2. k3s ------------------------------------------------------------
# (Se guarda la salida en una variable: con "pipefail", un grep -q que corta la
# tubería haría fallar la condición.)
K3S_ACTUAL=""
if command -v k3s >/dev/null 2>&1; then K3S_ACTUAL="$(k3s --version 2>/dev/null || true)"; fi
if [[ "$K3S_ACTUAL" == *"$K3S_VERSION"* ]]; then
  echo "==> k3s $K3S_VERSION ya está instalado"
else
  echo "==> Instalando k3s $K3S_VERSION"
  # El instalador oficial fija la versión con INSTALL_K3S_VERSION. Se instala
  # sin opciones de permisos especiales: el kubeconfig queda en modo 600 (root).
  curl -sfL https://get.k3s.io | INSTALL_K3S_VERSION="$K3S_VERSION" sh -
fi

# Primero se espera a que el nodo se REGISTRE: "kubectl wait --all" falla de
# inmediato si todavía no existe ningún nodo. Hasta 5 minutos (100 x 3 s).
echo "==> Esperando a que el nodo se registre"
registrado=0
for _ in $(seq 1 100); do
  if [ -n "$(kc get nodes --no-headers 2>/dev/null || true)" ]; then registrado=1; break; fi
  sleep 3
done
if [ "$registrado" -ne 1 ]; then
  echo "El nodo de k3s no se registró a tiempo. Revise: sudo journalctl -u k3s" >&2
  exit 1
fi
echo "==> Esperando a que el nodo esté Ready"
kc wait --for=condition=Ready node --all --timeout=300s

# -- 3. kubeconfig para el usuario de inicio de sesión -----------------
echo "==> Copiando el kubeconfig a $LOGIN_HOME/.kube/config"
install -d -m 700 -o "$LOGIN_USER" -g "$LOGIN_USER" "$LOGIN_HOME/.kube"
install -m 600 -o "$LOGIN_USER" -g "$LOGIN_USER" /etc/rancher/k3s/k3s.yaml "$LOGIN_HOME/.kube/config"

# -- 4. Objetos del cluster --------------------------------------------
# Mismo namespace y etiquetas que infra/k8s/namespace.yaml.
echo "==> Creando el namespace crediya"
cat > "$TMP_DIR/namespace.yaml" <<'YAML'
apiVersion: v1
kind: Namespace
metadata:
  name: crediya
  labels:
    app.kubernetes.io/part-of: crediya
YAML
kc apply -f "$TMP_DIR/namespace.yaml"

# Credenciales del registro: se piden solo si no llegaron por variable.
if [ -z "${ARTIFACTORY_REGISTRY:-}" ]; then
  read -r -p "Servidor del registro (p. ej. miempresa.jfrog.io): " ARTIFACTORY_REGISTRY
fi
if [ -z "${ARTIFACTORY_USER:-}" ]; then
  read -r -p "Usuario de Artifactory: " ARTIFACTORY_USER
fi
if [ -z "${ARTIFACTORY_TOKEN:-}" ]; then
  read -r -s -p "Token de acceso de Artifactory (no se muestra): " ARTIFACTORY_TOKEN
  echo
fi
if [ -z "$ARTIFACTORY_REGISTRY" ] || [ -z "$ARTIFACTORY_USER" ] || [ -z "$ARTIFACTORY_TOKEN" ]; then
  echo "Faltan datos del registro de Artifactory." >&2
  exit 1
fi
# Se arma un JSON a mano: se rechazan comillas y barras que lo romperían.
case "$ARTIFACTORY_REGISTRY$ARTIFACTORY_USER$ARTIFACTORY_TOKEN" in
  *\"* | *\\*) echo "Los datos del registro no pueden contener comillas ni barras invertidas." >&2; exit 1 ;;
esac

# Secret de tipo dockerconfigjson: es lo que Kubernetes usa para descargar
# imágenes privadas (imagePullSecrets). Se construye en un archivo temporal y
# se crea con --from-file: así ni el token ni su codificación pasan por la línea
# de comandos (donde cualquiera podría verlos con "ps"). Se actualiza siempre,
# porque el token puede haber cambiado.
echo "==> Creando el Secret artifactory-pull"
auth="$(printf '%s:%s' "$ARTIFACTORY_USER" "$ARTIFACTORY_TOKEN" | base64 -w0)"
# El subshell con umask 077 deja el archivo en modo 600 sin cambiar el umask del script.
( umask 077
  printf '{"auths":{"%s":{"username":"%s","password":"%s","auth":"%s"}}}' \
    "$ARTIFACTORY_REGISTRY" "$ARTIFACTORY_USER" "$ARTIFACTORY_TOKEN" "$auth" > "$TMP_DIR/dockerconfig.json" )
unset auth
kc -n crediya create secret generic artifactory-pull \
  --type=kubernetes.io/dockerconfigjson \
  --from-file=.dockerconfigjson="$TMP_DIR/dockerconfig.json" \
  --dry-run=client -o yaml | kc apply -f -

# crediya-secrets: NUNCA se reemplaza. PostgreSQL y RabbitMQ toman su usuario y
# clave solo en el primer arranque; si el Secret cambiara, los servicios dejarían
# de poder conectarse a una base que conserva las credenciales viejas.
if kc -n crediya get secret crediya-secrets >/dev/null 2>&1; then
  echo "==> crediya-secrets ya existe: no se modifica"
else
  echo "==> Creando crediya-secrets (los valores que falten se generan al azar)"
  DB_USER="${DB_USER:-crediya}"
  RABBITMQ_USER="${RABBITMQ_USER:-crediya}"
  DB_PASSWORD="${DB_PASSWORD:-$(openssl rand -hex 16)}"
  RABBITMQ_PASSWORD="${RABBITMQ_PASSWORD:-$(openssl rand -hex 16)}"
  JWT_SECRET="${JWT_SECRET:-$(openssl rand -hex 32)}"
  if [ "${#JWT_SECRET}" -lt 32 ]; then
    echo "JWT_SECRET debe tener al menos 32 caracteres." >&2
    exit 1
  fi
  ( umask 077
    {
      echo "DB_USER=$DB_USER"
      echo "DB_PASSWORD=$DB_PASSWORD"
      echo "RABBITMQ_USER=$RABBITMQ_USER"
      echo "RABBITMQ_PASSWORD=$RABBITMQ_PASSWORD"
      echo "JWT_SECRET=$JWT_SECRET"
    } > "$TMP_DIR/secrets.env" )
  kc -n crediya create secret generic crediya-secrets --from-env-file="$TMP_DIR/secrets.env"
fi

# -- Siguientes pasos ---------------------------------------------------
# La IP pública se pregunta al servicio de metadatos de AWS (IMDSv2); si no
# responde, se deja un marcador.
IP="<ip-publica>"
if TOKEN="$(curl -s -m 2 -X PUT http://169.254.169.254/latest/api/token -H 'X-aws-ec2-metadata-token-ttl-seconds: 60' 2>/dev/null)" && [ -n "$TOKEN" ]; then
  IP="$(curl -s -m 2 -H "X-aws-ec2-metadata-token: $TOKEN" http://169.254.169.254/latest/meta-data/public-ipv4 2>/dev/null || echo "$IP")"
fi

# Llave pública del servidor SSH. Se guarda en el secreto EC2_HOST_KEY del
# entorno "ec2" de GitHub. Esa llave vive en el disco raíz: sobrevive a un
# apagado y encendido, aunque la IP pública cambie.
HOST_KEY_FILE="/etc/ssh/ssh_host_ed25519_key.pub"
HOST_KEY_LINE=""
HOST_KEY_FP=""
if [ -r "$HOST_KEY_FILE" ]; then
  HOST_KEY_LINE="$(awk 'NR==1 {print $1, $2}' "$HOST_KEY_FILE")"
  HOST_KEY_FP="$(ssh-keygen -lf "$HOST_KEY_FILE" 2>/dev/null || true)"
fi

cat <<EOF

==========================================================
Instancia lista. Siguientes pasos:
  1. En GitHub, guarde la llave del servidor como secreto EC2_HOST_KEY del
     entorno "ec2" (Settings > Environments > ec2). Valor:

       ${HOST_KEY_LINE:-<no se encontró $HOST_KEY_FILE>}

     Huella para comparar con el registro del sistema de la consola de EC2:
       ${HOST_KEY_FP:-<sin huella>}
  2. En GitHub, ejecute el flujo "Deploy EC2" (deploy.yml) con la etiqueta
     (SHA corto) de unas imágenes ya publicadas por cd.yml.
  3. Abra http://$IP/ en el navegador.
  4. Compruebe que nginx ve la IP real del cliente:
       kubectl -n crediya logs deploy/web
     (la IP de las peticiones debe ser la suya, no 10.42.x.x).
==========================================================
EOF
