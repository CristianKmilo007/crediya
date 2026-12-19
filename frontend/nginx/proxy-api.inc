# Cabeceras comunes de todos los reenvíos de /api (ver default.conf.template).
# Cada location las incluye con "include". No es una plantilla: no lleva
# variables de entorno, solo variables propias de nginx.

# Host original que pidió el navegador (con su puerto).
proxy_set_header Host $http_host;
# Esquema con el que llegó el cliente (http o https).
proxy_set_header X-Forwarded-Proto $scheme;
# IP real del cliente. SOBRESCRIBE lo que mande el navegador: usar
# $proxy_add_x_forwarded_for permitiría falsificarla. Si nginx está detrás de
# un proxy de confianza, $remote_addr ya es la IP que ese proxy vio (módulo
# realip, ver default.conf.template).
proxy_set_header X-Forwarded-For $remote_addr;
# Cabeceras de reenvío que el cliente podría mandar para cambiar el host, el
# puerto o la ruta que ve el servicio. Tomcat (estrategia "native") las
# respetaría; un valor vacío hace que nginx no las envíe. Host ya lleva el
# host y el puerto del navegador.
proxy_set_header X-Forwarded-Host "";
proxy_set_header X-Forwarded-Port "";
proxy_set_header X-Forwarded-Prefix "";
proxy_set_header Forwarded "";
# Los servicios no necesitan conexión persistente especial.
proxy_http_version 1.1;
proxy_set_header Connection "";
# Tiempos: si un servicio no responde, falla rápido con 504 en vez de colgar.
proxy_connect_timeout 5s;
proxy_read_timeout 30s;
