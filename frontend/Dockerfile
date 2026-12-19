# syntax=docker/dockerfile:1
# =====================================================================
# Imagen web de CrediYa: la aplicación Angular servida por nginx.
#
#   1. "build": Node 22 instala las dependencias y genera el build de
#      producción (archivos estáticos).
#   2. Etapa final: nginx sin privilegios (puerto 8080) que sirve esos
#      archivos y reenvía /api a los microservicios por su nombre.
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

# Configuración del servidor: SPA con "index.html" de respaldo y proxy /api.
COPY nginx/default.conf /etc/nginx/conf.d/default.conf
# Cabeceras comunes del proxy; default.conf las incluye con "include".
COPY nginx/proxy-api.inc /etc/nginx/conf.d/proxy-api.inc
COPY --from=build /build/dist/crediya-web/browser /usr/share/nginx/html

# Solo documenta el puerto; Compose decide si se publica.
EXPOSE 8080
