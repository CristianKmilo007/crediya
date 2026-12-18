# CrediYa Web

Aplicación Angular 21 de CrediYa, una demostración de crédito de consumo para un banco. Hoy incluye:

- el **simulador** público (`/`): monto y plazo con deslizadores, cuota en un cupón con borde perforado,
  proyección indicativa de las cuotas (tabla y gráfico);
- el **ingreso** (`/ingresar`) con sesión por rol (cliente o analista);
- el **shell** de la aplicación: un layout único (público o con barra lateral según haya sesión), migas de pan,
  menú de usuario;
- el área del **cliente**: "Mis solicitudes", el formulario de **nueva solicitud** (con la cuota estimada) y las
  **notificaciones**;
- pantallas provisionales ("Esta sección estará disponible pronto.") para los créditos y la bandeja del
  analista, que ya están protegidas por rol y se reemplazarán por las reales.

Está escrita para leerla viniendo de React y NestJS: los comentarios del código nombran el equivalente
cuando ayuda (signals ↔ `useState`/`useMemo`, interceptors ↔ axios o interceptors de Nest, guards ↔ rutas
protegidas o guards de Nest, inyección de dependencias ↔ providers de Nest).

## Cómo ejecutarla

Requisitos: Node 22 y npm 10 (el proyecto usa Angular 21; Angular 22 pide un Node más nuevo).

```bash
cd frontend
npm ci            # instala exactamente lo que dice package-lock.json
npm start         # servidor de desarrollo en http://localhost:4200 (necesita el backend en marcha)
npm test          # pruebas unitarias (Vitest), una sola ejecución
npm run test:watch  # pruebas en modo vigilancia
npm run build     # compilación de producción en dist/crediya-web
```

`npm start` reenvía las llamadas `/api/...` a los tres servicios (puertos 8081, 8082 y 8083), así que antes
hay que levantar el backend (ver el README de cada servicio y el `docker-compose.yml` de la raíz). Sin
backend la pantalla carga, pero el simulador mostrará "No fue posible conectar con el servidor. Intente de
nuevo.": con el servicio caído el proxy de desarrollo responde 502 (o 5xx) sin el cuerpo estándar de la API
(`{ codigo, mensaje }`), y la aplicación trata esas respuestas, igual que el estado 0, 502, 503 y 504, como un
problema de conexión. Un 500 real del servicio (con su `ERROR_INTERNO`) sí muestra el aviso genérico.

> `npm ci` es la forma recomendada de instalar. Una instalación desde cero con `npm install` puede fallar
> con `Cannot read properties of null (reading 'edgesOut')` (un error de npm 10 al resolver peer
> dependencies de Vitest); con el `package-lock.json` ya resuelto no ocurre.

## Usuarios de demostración

| Usuario | Clave | Rol | Aterriza en |
|---|---|---|---|
| `cliente1` | `cliente123` | CLIENTE (Ana Gómez, `CLI-001`) | `/solicitudes` |
| `cliente2` | `cliente123` | CLIENTE (Luis Pérez, `CLI-002`) | `/solicitudes` |
| `analista1` | `analista123` | ANALISTA (Marta Ríos) | `/analista` |

Son los usuarios del servicio de solicitudes (en memoria, con clave BCrypt). No se muestran en la pantalla de
ingreso a propósito.

## Estructura de carpetas

```
frontend/
├─ src/
│  ├─ main.ts                 arranque (equivale al main.tsx de React / main.ts de Nest)
│  ├─ styles.css              Tailwind 4, fuentes, paleta de la marca (tokens CSS de Zard)
│  └─ app/
│     ├─ app.ts               componente raíz: router-outlet + contenedor de avisos (toasts)
│     ├─ app.config.ts        providers globales (router, HTTP, interceptors, locale es-CO)
│     ├─ app.routes.ts        tabla de rutas, guards y migas
│     ├─ core/                servicios únicos de toda la app
│     │  ├─ auth/             SessionStore (signals), LoginService, guards, lectura del JWT
│     │  ├─ http/             interceptors de autenticación y de errores, ApiError, carga remota
│     │  └─ layout/           ShellComponent y el layout único (con o sin barra lateral)
│     ├─ shared/
│     │  ├─ components/       copias de Zard UI (no se editan; ver su README)
│     │  ├─ core/ y utils/    ayudas que Zard copia junto con sus componentes
│     │  └─ ui/               piezas propias hechas con Zard: cupón, encabezado, gráfico, dinero, fechas, badge de estado
│     ├─ features/            una carpeta por pantalla o flujo de negocio
│     │  ├─ login/            containers/ components/ models/
│     │  ├─ simulador/        data-access/ containers/ components/ models/
│     │  ├─ solicitudes/      data-access/ containers/ components/ models/  (lista y formulario)
│     │  ├─ notificaciones/   data-access/ containers/ components/ models/
│     │  └─ pantallas-provisionales/   páginas "pendiente" y "no encontrada"
│     └─ testing/             ayudas solo para pruebas (fabricar JWT, respuestas de login, datos de ejemplo)
├─ proxy.conf.mjs             proxy del servidor de desarrollo
└─ *.json                     configuración (ver la tabla más abajo)
```

Reglas de organización:

- **Container–presentational.** Los *containers* (`containers/`) inyectan servicios y poseen el estado; los
  *componentes presentacionales* (`components/`) solo reciben `input()` y emiten `output()`. Son los
  "smart/dumb components" de React.
- **Atomic design.** Los átomos son los componentes de Zard (`shared/components`); las moléculas y organismos
  propios están en `shared/ui` y en `features/*/components`.
- **`data-access/`** guarda los servicios que llaman a la API de esa feature (un `useQuery`/repositorio por
  operación). El login vive en `core/auth/login.service.ts` porque abre la sesión, que es de toda la app.
- **`models/`** guarda los tipos y las funciones puras del dominio de la feature (por ejemplo, la proyección de
  amortización), fáciles de probar sin Angular.

## Rutas y roles

| Ruta | Quién | Pantalla |
|---|---|---|
| `/` | Todos | Simulador (con o sin sesión) |
| `/ingresar` | Solo sin sesión (`soloInvitadoGuard`) | Ingreso; honra `?returnUrl=` |
| `/solicitudes` | CLIENTE | Mis solicitudes: lista con estado, motivo de rechazo y enlace a créditos |
| `/solicitudes/nueva` | CLIENTE | Formulario de solicitud con cuota estimada; acepta `?monto=&plazo=` del simulador |
| `/creditos`, `/creditos/:id` | CLIENTE | Provisional |
| `/notificaciones` | CLIENTE | Notificaciones con icono por tipo y fecha relativa |
| `/analista` | ANALISTA | Provisional |
| cualquier otra | Todos | "No encontramos esta página" |

Un rol equivocado va a su propia pantalla de inicio (un analista que escribe `/creditos` termina en
`/analista`); sin sesión se va a `/ingresar?returnUrl=...`. Los guards mejoran la experiencia; **la seguridad
real la imponen los servicios**, que validan el token y el rol en cada petición.

### Interceptors

- **Autenticación**: agrega `Authorization: Bearer <token>` solo a rutas `/api/` del mismo origen y nunca al
  login.
- **Errores**: convierte la respuesta `{ codigo, mensaje, detalles }` en un `ApiError` tipado (con
  `retryAfterSeconds` para el 429). Un 401 en cualquier llamada salvo el login cierra la sesión y lleva a
  `/ingresar?returnUrl=...` (varias respuestas 401 a la vez producen un solo aviso y una sola navegación); un
  500 `ERROR_INTERNO` muestra un aviso; sin conexión devuelve "No fue posible conectar con el servidor. Intente
  de nuevo."

### Simulador

Recalcula mientras se mueven los controles (espera de 500 ms de calma y cancela la petición anterior). Si
recibe un 429 `LIMITE_EXCEDIDO` muestra la espera indicada por `Retry-After`, la cuenta hacia atrás y vuelve
a consultar al terminar. La API no devuelve el calendario de cuotas: la tabla y el gráfico son una
**proyección indicativa** calculada en el navegador (`models/amortizacion.ts`) y rotulada como estimación;
cartera calcula las cuotas definitivas al desembolsar.

### Layout y cierre de sesión

Hay un solo `<router-outlet>` y un solo layout (`core/layout/components/layout.ts`): con sesión dibuja la barra
lateral y la barra superior; sin sesión, el encabezado público. Lo que cambia es lo que rodea a la página, nunca
la página. Antes había dos layouts alternados con un `@if`: al cerrar sesión (o al recibir un 401) el outlet se
recreaba y la página protegida se activaba otra vez dentro del layout público, pidiendo datos sin token.
El enlace "Ir al contenido" mueve el foco al `<main>` (un `href="#contenido"` se resolvería contra `<base href="/">`
y navegaría a `/`).

### Mis solicitudes (`/solicitudes`)

Lista de `GET /api/solicitudes/mias` con el estado como badge (`PENDIENTE` "En revisión", `APROBADA` "Aprobada",
`RECHAZADA` "Rechazada"), monto, plazo, cuota, fecha y, en las rechazadas, el motivo; las aprobadas enlazan a
"Mis créditos". Es una tabla desde 768 px y una tarjeta por solicitud en pantallas angostas. Muestra
esqueletos al cargar, un estado vacío con enlace al simulador y una alerta con "Reintentar" ante un error.

### Nueva solicitud (`/solicitudes/nueva`)

Formulario reactivo tipado (monto 1.000.000–50.000.000, plazo 6–60 meses, ingresos mayores que cero). Se prellena
con `?monto=&plazo=` si son enteros dentro de rango (los inválidos se ignoran). Debajo de los campos muestra la
**cuota estimada** de `GET /api/simulaciones` (la misma lógica del simulador: espera de 500 ms, cancelación y
pausa por 429, en `simulador/data-access/simulacion-en-vivo.ts`) y qué porcentaje de los ingresos declarados
representa; por encima del 30 % advierte que la solicitud podría ser rechazada, sin impedir el envío (la regla
la aplica el analista al aprobar). Los `detalles` de un 400 aparecen junto a su campo; los demás errores, en una
alerta. Al enviar bien vuelve a "Mis solicitudes" con un aviso.

Nota técnica: el `input` de Zard UI entrega siempre `string`, así que los controles del formulario guardan texto
y los números salen de `aNumero()` (`models/solicitud-form.ts`).

### Notificaciones (`/notificaciones`)

Lista de `GET /api/notificaciones` (las 100 más recientes del cliente) con un icono por tipo, el mensaje como
texto plano y la fecha relativa ("hace 5 minutos"); al pasar el cursor, y para lectores de pantalla, la fecha
exacta en hora de Colombia. No hay sondeo: se carga al abrir y con el botón "Actualizar".

## Sesión: qué se guarda y qué riesgo tiene

La respuesta del login y el vencimiento del token (`exp`, leído del JWT sin librerías) se guardan en una
`signal` y se copian en `sessionStorage`: sobrevive a recargar la página y se borra al cerrar la pestaña. La
sesión termina sola cuando pasa `exp` (con el aviso "Su sesión expiró. Ingrese de nuevo.").

**Compromiso aceptado para la demostración:** `sessionStorage` es legible por cualquier script de la página,
así que un ataque XSS podría robar el token. En producción se usaría una cookie `httpOnly` emitida por un
backend-for-frontend (el JavaScript nunca vería el token). El token tampoco se valida en el navegador: no
tiene el secreto y no debe tenerlo.

## Proxy de desarrollo

`proxy.conf.mjs` (referenciado en `angular.json`, `serve.options.proxyConfig`) reenvía cada prefijo al servicio
que lo atiende, así el navegador siempre llama a rutas relativas y no hace falta CORS:

| Prefijo | Servicio | Puerto |
|---|---|---|
| `/api/auth`, `/api/simulaciones`, `/api/solicitudes` | solicitudes | 8081 |
| `/api/creditos` | cartera | 8082 |
| `/api/notificaciones` | notificaciones | 8083 |

En producción el mismo reenvío lo hace nginx (imagen del frontend), por eso el código no cambia entre entornos.

## Archivos de configuración JSON

JSON no admite comentarios y varias herramientas reescriben estos archivos, así que se explican aquí.

| Archivo | Qué es y qué contiene | Equivalente en React / Nest |
|---|---|---|
| `package.json` | Dependencias y scripts (`start`, `build`, `test`, `test:watch`). Las de Zard (`@angular/cdk`, `class-variance-authority`, `clsx`, `tailwind-merge`, `@ng-icons`, `ngx-sonner`) y las fuentes (`@fontsource-variable/*`) son dependencias de la aplicación. | `package.json` de cualquier proyecto Node |
| `package-lock.json` | Versiones exactas de todo el árbol de dependencias; `npm ci` lo respeta. Se versiona para que cualquiera instale lo mismo. | igual |
| `angular.json` | Configuración del workspace de Angular CLI: cómo se compila (`build`: entrada `src/main.ts`, estilos, archivos de `public/`, presupuestos de tamaño: aviso a 700 kB y error a 1 MB del bundle inicial), cómo se sirve (`serve`: usa `proxy.conf.mjs`) y cómo se prueba (`test`: Vitest). | `vite.config.ts` + scripts, o `nest-cli.json` |
| `tsconfig.json` | Opciones base de TypeScript para todo el proyecto: modo `strict`, y el alias `@/*` → `src/app/*` (por eso se importa `@/core/...`). Incluye las opciones del compilador de plantillas (`strictTemplates`). | `tsconfig.json` |
| `tsconfig.app.json` | Extiende la base para el código de la aplicación (`src/**/*.ts` sin las pruebas). | `tsconfig.build.json` de Nest |
| `tsconfig.spec.json` | Extiende la base para las pruebas (`*.spec.ts`) y agrega los tipos globales de Vitest (`describe`, `it`, `expect`, `vi`). | `tsconfig` de Jest/Vitest |
| `components.json` | Configuración del CLI de Zard UI: estilo, iconos (Lucide), archivo del tema (`src/styles.css`), alias de carpetas (los componentes se copian a `@/shared/components`). Solo lo lee `zard-cli`. | `components.json` de shadcn/ui |
| `.postcssrc.json` | Activa el plugin de Tailwind 4 para PostCSS (`@tailwindcss/postcss`); Angular lo lee al compilar los estilos. | `postcss.config.js` |
| `.prettierrc` | Formato del código: 100 columnas, comillas simples, plantillas HTML con el analizador de Angular. | igual |

`.editorconfig` (no es JSON) fija sangría de 2 espacios y codificación UTF-8 en cualquier editor.

## Pruebas

`npm test` ejecuta Vitest a través de `ng test` (sin zone.js ni navegador real: usa jsdom). Cubren el store de
sesión (decodificación, persistencia, vencimiento), los interceptors, los guards, las migas y el shell con el
router real (cierre de sesión, 401 simultáneos, layout que no recrea la página), los formatos de dinero y fecha,
la proyección de amortización, el contenedor de login y el simulador (parámetros de la consulta, espera por 429,
destino del botón de solicitud). Las pantallas del cliente se prueban por su forma de petición, filas y badges,
estados vacío y de error, prellenado y validación del formulario, la advertencia del 30 %, los `detalles` de un
400, la navegación con aviso al enviar, los iconos por tipo y la fecha relativa. Las pruebas HTTP usan
`provideHttpClientTesting()`: no hay red real.

## Diseño

Paleta de la marca aplicada con los tokens de Zard en `src/styles.css`: tinta `#10231C` (texto), cafetal
`#1E5B43` (primario), hoja `#DDEBE3` (superficies resaltadas), papel `#F7F8F6` (fondo), oro `#B7862B`
(acento decorativo, nunca texto) y cereza `#B4233C` (errores). Tipografía autoalojada: Archivo (titulares y
montos, con cifras tabulares) y Atkinson Hyperlegible Next (texto). El elemento distintivo es el **cupón** con
borde perforado (`shared/ui/cupon.ts`). Foco visible por teclado en todo elemento interactivo, adaptado desde
360 px de ancho y con `prefers-reduced-motion` respetado. El modo oscuro está fuera de alcance.
