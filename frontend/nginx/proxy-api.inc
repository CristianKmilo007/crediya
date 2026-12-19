# Cabeceras comunes de todos los reenvíos de /api (ver default.conf).

# Host original que pidió el navegador.
proxy_set_header Host $http_host;
# Esquema con el que llegó el cliente (http o https).
proxy_set_header X-Forwarded-Proto $scheme;
# IP real del cliente. SOBRESCRIBE lo que mande el navegador: usar
# $proxy_add_x_forwarded_for permitiría falsificarla.
proxy_set_header X-Forwarded-For $remote_addr;
# Los servicios no necesitan conexión persistente especial.
proxy_http_version 1.1;
proxy_set_header Connection "";
# Tiempos: si un servicio no responde, falla rápido con 504 en vez de colgar.
proxy_connect_timeout 5s;
proxy_read_timeout 30s;
