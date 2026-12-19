# syntax=docker/dockerfile:1
# =====================================================================
# Imagen web de CrediYa: la aplicación Angular servida por nginx.
#
#   1. "build": Node 22 instala las dependencias y genera el build de
#      producción (archivos estáticos).
#   2. Etapa final: nginx sin privilegios (puerto 8080) que sirve esos
#      archivos y reenvía /api a los microservicios. Su configuración es una
#      plantilla que se completa al arrancar (ver más abajo).
#
# Construir desde la raíz del repositorio con Compose:
#   docker compose --profile app build web
# =====================================================================

# ---------------------------------------------------------------------
# Etapa 1: compilar la aplicación
# ---------------------------------------------------------------------
FROM node:22-alpine AS build
WORKDIR /build

# Primero solo los archivos de dependencias: mientras no cambien, Docker
# reutiliza la capa y no reinstala. "npm ci" instala exactamente lo que
# dice package-lock.json (reproducible).
COPY package.json package-lock.json ./
# El cache mount conserva la caché de npm entre construcciones.
RUN --mount=type=cache,target=/root/.npm npm ci

COPY . .
# Desactiva la telemetría de Angular CLI. El build de producción es la
# configuración por defecto de "ng build" y deja todo en
# dist/crediya-web/browser.
ENV NG_CLI_ANALYTICS=false
RUN npm run build

# ---------------------------------------------------------------------
# Etapa 2: nginx sin privilegios
# ---------------------------------------------------------------------
# La variante "unprivileged" corre como usuario no root y escucha en el
# puerto 8080 (un usuario normal no puede abrir puertos por debajo de 1024).
FROM nginxinc/nginx-unprivileged:1.27-alpine

# Plantilla del servidor: SPA con "index.html" de respaldo y proxy /api. Al
# arrancar, la imagen de nginx ejecuta envsubst sobre /etc/nginx/templates/*.template
# y escribe el resultado en /etc/nginx/conf.d/default.conf (por eso conf.d debe
# seguir siendo escribible y no se marca el sistema de archivos como solo lectura).
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
# Cabeceras comunes del proxy. Va en snippets/ y no en conf.d/ para que ni el
# resultado de la plantilla ni "include conf.d/*.conf" la afecten.
COPY nginx/proxy-api.inc /etc/nginx/snippets/proxy-api.inc
COPY --from=build /build/dist/crediya-web/browser /usr/share/nginx/html

# Variables de la plantilla (envsubst no tiene valores por defecto, por eso se
# fijan aquí). Los valores son los de Docker Compose; Kubernetes los sobrescribe.
#  - NGINX_ENTRYPOINT_LOCAL_RESOLVERS: la imagen lee /etc/resolv.conf y deja los
#    servidores DNS en NGINX_LOCAL_RESOLVERS (127.0.0.11 en Compose, CoreDNS en Kubernetes).
#  - CREDIYA_*_UPSTREAM: host y puerto de cada servicio. En Kubernetes llevan el
#    nombre completo (solicitudes.crediya.svc.cluster.local:8081).
#  - CREDIYA_REAL_IP_FROM: proxies de los que se acepta X-Forwarded-For. Por
#    defecto solo el propio contenedor (no se confía en nadie externo).
#  - NGINX_ENVSUBST_FILTER: expresión regular con los nombres que envsubst puede
#    sustituir; así las variables propias de nginx ($uri, $destino...) quedan intactas.
ENV NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1 \
    NGINX_ENVSUBST_FILTER="^(CREDIYA_|NGINX_LOCAL_RESOLVERS)" \
    CREDIYA_SOLICITUDES_UPSTREAM=solicitudes:8081 \
    CREDIYA_CARTERA_UPSTREAM=cartera:8082 \
    CREDIYA_NOTIFICACIONES_UPSTREAM=notificaciones:8083 \
    CREDIYA_REAL_IP_FROM=127.0.0.1/32

# Solo documenta el puerto; Compose decide si se publica.
EXPOSE 8080
