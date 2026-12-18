/**
 * Proxy del servidor de desarrollo (`npm start`).
 *
 * Qué hace: el navegador siempre llama a rutas relativas como `/api/simulaciones`, y el servidor de
 * desarrollo de Angular reenvía cada prefijo al microservicio que lo atiende. Así el frontend no
 * conoce puertos ni hosts, y no hace falta configurar CORS en los servicios.
 *
 * Por qué: en producción nginx hace exactamente este reenvío (`/api` hacia los servicios por nombre),
 * de modo que el código de la aplicación es idéntico en ambos entornos.
 *
 * Equivalente en React: el campo `proxy` de Vite (`server.proxy`) o de Create React App.
 *
 * Los prefijos salen de los controladores de cada servicio:
 *   solicitudes    (8081): /api/auth, /api/simulaciones, /api/solicitudes
 *   cartera        (8082): /api/creditos
 *   notificaciones (8083): /api/notificaciones
 */

/** Opciones comunes: no se valida TLS (no hay) y se conserva el host original en el reenvío. */
const comun = { changeOrigin: false, secure: false };

export default {
  '/api/auth': { target: 'http://localhost:8081', ...comun },
  '/api/simulaciones': { target: 'http://localhost:8081', ...comun },
  '/api/solicitudes': { target: 'http://localhost:8081', ...comun },
  '/api/creditos': { target: 'http://localhost:8082', ...comun },
  '/api/notificaciones': { target: 'http://localhost:8083', ...comun },
};
