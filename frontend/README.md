# CrediYa Web

Aplicación Angular 21 de CrediYa, una demostración de crédito de consumo para un banco. Hoy incluye:

- el **simulador** público (`/`): monto y plazo con deslizadores, cuota en un cupón con borde perforado,
  proyección indicativa de las cuotas (tabla y gráfico);
- el **ingreso** (`/ingresar`) con sesión por rol (cliente o analista);
- el **shell** de la aplicación: un layout único (público o con barra lateral según haya sesión), migas de pan,
  menú de usuario;
- el área del **cliente**: "Mis solicitudes", el formulario de **nueva solicitud** (con la cuota estimada), las
  **notificaciones** y los **créditos** (lista, detalle con talonario de cuotas, movimientos y pago simulado);
- la **bandeja del analista** (`/analista`): solicitudes por estado, con aprobar y rechazar (con motivo).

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
| `iassoftware` | `iassoftware123` | CLIENTE (IAS Software, `CLI-003`) | `/solicitudes` |
| `keppri` | `keppri123` | CLIENTE (Keppri, `CLI-004`) | `/solicitudes` |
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
│     │  ├─ reloj.ts          token `RELOJ`: "ahora" inyectable para poder probar lo que depende del día
│     │  └─ layout/           ShellComponent y el layout único (con o sin barra lateral)
│     ├─ shared/
│     │  ├─ components/       copias de Zard UI (ediciones locales listadas en su README)
│     │  ├─ core/ y utils/    ayudas que Zard copia junto con sus componentes
│     │  └─ ui/               piezas propias hechas con Zard: cupón, encabezado, gráfico, dinero, fechas, badge de estado
│     ├─ features/            una carpeta por pantalla o flujo de negocio
│     │  ├─ login/            containers/ components/ models/
│     │  ├─ simulador/        data-access/ containers/ components/ models/
│     │  ├─ solicitudes/      data-access/ containers/ components/ models/  (lista y formulario)
│     │  ├─ notificaciones/   data-access/ containers/ components/ models/
│     │  ├─ creditos/         data-access/ containers/ components/ models/  (lista, detalle, talonario, pago)
│     │  ├─ analista/         data-access/ containers/ components/ models/  (bandeja: filtro, lista, diálogos)
│     │  └─ pantallas-provisionales/   página "no encontrada"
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
| `/creditos` | CLIENTE | Mis créditos: una tarjeta por crédito con estado, saldo, avance de cuotas y próxima cuota |
| `/creditos/:id` | CLIENTE | Detalle del crédito: resumen, talonario de cuotas, movimientos y pago |
| `/notificaciones` | CLIENTE | Notificaciones con icono por tipo y fecha relativa |
| `/analista` | ANALISTA | Bandeja de solicitudes: filtro por estado, aprobar y rechazar con motivo |
| cualquier otra | Todos | "No encontramos esta página" |

Un rol equivocado va a su propia pantalla de inicio (un analista que escribe `/creditos` termina en
`/analista`); sin sesión se va a `/ingresar?returnUrl=...`. Los guards mejoran la experiencia; **la seguridad
real la imponen los servicios**, que validan el token y el rol en cada petición.

### Interceptors

- **Autenticación**: agrega `Authorization: Bearer <token>` solo a rutas `/api/` del mismo origen y nunca al
  login.
- **Errores**: convierte la respuesta `{ codigo, mensaje, detalles }` en un `ApiError` tipado (con
  `retryAfterSeconds` para el 429). Un 401 de una llamada a la API propia (`/api/` del mismo origen) salvo el
  login cierra la sesión y lleva a `/ingresar?returnUrl=...` (el 401 de un tercero o de un recurso estático no
  la toca; varias respuestas 401 a la vez producen un solo aviso y una sola navegación; el 401 tardío de una
  petición enviada con un token anterior, o cuando la sesión ya terminó, no hace nada); un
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

### Mis créditos (`/creditos`)

Lista de `GET /api/creditos` (el más reciente primero). Cada crédito es una tarjeta con su estado como badge
(`VIGENTE` "Vigente", `PAGADO` "Pagado"), monto, saldo pendiente, cuota mensual, las cuotas pagadas como barra de
progreso con su texto ("3 de 24 cuotas pagadas"), la próxima cuota (número, fecha de vencimiento y valor) y el
enlace "Ver detalle". Muestra esqueletos al cargar, un estado vacío que enlaza a "Mis solicitudes" y una alerta
con "Reintentar" ante un error.

### Detalle del crédito (`/creditos/:id`)

`GET /api/creditos/{id}`: un resumen (monto, saldo, cuota, tasa E.A., plazo, desembolso y estado) y dos pestañas.
Un 404 `CREDITO_NO_ENCONTRADO` (no existe o es de otro cliente: cartera no distingue) muestra "No encontramos
este crédito" con un enlace de vuelta.

- **Cuotas (el talonario).** La próxima cuota por pagar es un cupón completo con su número, su fecha de
  vencimiento, el valor, el capital, el interés y el botón "Pagar cuota". Las demás siguen en orden como cupones
  compactos en una cuadrícula que se adapta al ancho (con 60 cuotas sigue siendo legible): las pagadas llevan el
  sello "Pagada" (`.sello-pagada`) y la fecha del pago; las vencidas (su día es anterior a hoy en Bogotá y no se
  pagaron) se marcan "Vencida" en cereza. "Hoy" sale del token inyectable `RELOJ` (`core/reloj.ts`), así las
  pruebas lo fijan. Solo la próxima cuota se puede pagar: cartera exige el orden.
- **Movimientos.** Se piden la primera vez que se abre la pestaña: `GET /api/creditos/{id}/movimientos?limite=20`,
  del más reciente al más antiguo, con tipo (texto e icono), valor, saldo después, número de cuota y fecha.
  "Cargar más" envía `siguienteCursor` como `antesDe`, agrega la página a la lista y desaparece cuando el cursor
  es `null`. El contenedor acumula las páginas en su propia señal (`crearCargaRemota` reemplaza sus datos en cada
  carga); si pedir otra página falla, los movimientos ya cargados se conservan y la alerta ofrece "Reintentar".
  En cambio, si falla la **primera** página (la carga inicial o la recarga tras un pago) se descartan la lista y
  el cursor, para que "Cargar más" nunca agregue páginas a una lista vencida.
- **Cuadrícula.** Los cupones compactos de una fila miden lo mismo (cada celda llena su alto) y "Vence el" va en
  su propia línea con la fecha sin partirse.

**Fechas de vencimiento.** `fechaVencimiento` es una fecha sin hora (`2027-01-18`). Nunca se pasa por
`new Date("2027-01-18")`, que es la medianoche UTC y en Bogotá (UTC−5) se vería como el día anterior:
`fechaSolaCorta`, `fechaSolaLarga` y `hoyEnBogota` (en `shared/ui/fecha.ts`) arman el día sin convertirlo.

### El pago y la `Idempotency-Key`

"Pagar cuota" abre una confirmación (el `alert-dialog` de Zard): "Pagar la cuota N", el monto y la frase de que
el pago es simulado. **Nunca se piden datos de tarjeta ni de cuenta.** Al confirmar se envía
`POST /api/creditos/{id}/cuotas/{numero}/pago` con la cabecera `Idempotency-Key`:

- Cada intento (cada diálogo confirmado) genera su propia llave con `crypto.randomUUID()`.
- La llave solo se reutiliza para **reintentar ese mismo intento tras un error de conexión** (estado 0 o
  `SIN_CONEXION`): el diálogo sigue abierto con el mensaje y el botón pasa a "Reintentar pago". Si la primera
  petición sí había llegado al servidor, el reintento recibe 409 `PAGO_DUPLICADO` en lugar de cobrar dos veces
  (el mismo patrón de Stripe). La llave sobrevive también a cerrar y reabrir el diálogo para **la misma cuota**;
  si la próxima cuota ya es otra, se usa una llave nueva.
- Tras un éxito o un error de negocio la llave se descarta: el siguiente intento es otro pago.
- Mientras la petición viaja el diálogo no se puede cerrar (ni con Escape, ni con el fondo, ni con "Cancelar").
  Cerrarlo tras un error de conexión recarga el crédito y los movimientos ya cargados, por si el pago sí llegó.

Respuestas: con éxito aparece el aviso "Pago registrado: la cuota N quedó pagada." y se recargan el crédito y,
si ya estaban cargados, los movimientos; un 409 `PAGO_DUPLICADO` recarga y dice "Este pago ya estaba
registrado."; un 409 `CUOTA_YA_PAGADA` recarga y dice "Esta cuota ya estaba pagada."; un 422
`CUOTA_FUERA_DE_ORDEN` (y cualquier otro error: 409 `ESTADO_INVALIDO` si el crédito ya estaba pagado, 409
`CONFLICTO_CONCURRENCIA`, 404) muestra el mensaje del backend en una alerta y recarga. Un crédito `PAGADO` no
ofrece pagar y muestra "Crédito pagado".

### Bandeja del analista (`/analista`)

`GET /api/solicitudes?estado=PENDIENTE|APROBADA|RECHAZADA`. Un toggle-group de Zard (selección única) elige
Pendientes (por defecto), Aprobadas o Rechazadas; pulsar la opción activa no la apaga. Cambiar el filtro vuelve a
pedir la lista con `crearCargaRemota`, que cancela la petición anterior (una respuesta lenta nunca pisa una más
nueva), y mientras llega la lista nueva se ven esqueletos, nunca las filas del otro estado.

- **Datos.** Cliente (el servicio solo entrega su identificador), monto, plazo, cuota, ingresos, la cuota como
  parte de los ingresos ("34,6 %"), cuándo se recibió (fecha relativa con la exacta en `title` y en texto para
  lectores) y el estado como badge. Las resueltas muestran cuándo se resolvieron y, las rechazadas, el motivo.
  Es una tabla con `caption` desde 1280 px y una tarjeta por solicitud en pantallas más angostas.
- **Orden.** Las pendientes, de la más antigua a la más reciente (una fila de espera); las resueltas, la
  resuelta más recientemente primero. Se ordena en el cliente, sin depender del servicio.
- **Regla del 30 %.** Si la cuota supera el 30 % de los ingresos la fila lo dice con texto visible ("Supera el
  30 % de los ingresos"), "Aprobar" queda deshabilitado y se explica por qué; "Rechazar" sigue disponible.
  Exactamente 30 % se puede aprobar: se compara en centavos enteros (`superaCapacidadDePago`).
- **Aprobar.** Un alert-dialog ("¿Aprobar la solicitud de CLI-001?", con monto, plazo y cuota). Sin cuerpo en
  la petición. Éxito: aviso "Solicitud aprobada. El cliente verá su crédito en unos segundos." y recarga (cartera
  crea el crédito a partir del evento de RabbitMQ). Un 422 `CAPACIDAD_DE_PAGO_INSUFICIENTE` muestra una alerta que
  explica la regla y recarga.
- **Rechazar.** Un dialog (no un alert-dialog, porque contiene un formulario) con un textarea "Motivo del
  rechazo": obligatorio, se recorta, no puede quedar en blanco y admite hasta 500 caracteres, con un contador en
  vivo. Un 400 `DATOS_INVALIDOS` muestra sus detalles.
- **Dos acciones, mismos errores.** Mientras la petición viaja ninguno de los diálogos se puede cerrar y el
  botón queda ocupado; un error de conexión los deja abiertos con "Reintentar" (y cerrarlos recarga la lista);
  un 409 `ESTADO_INVALIDO` ("Esta solicitud ya fue resuelta.") o `CONFLICTO_CONCURRENCIA` ("La solicitud cambió
  mientras la revisaba; la lista se actualizó.") avisan y recargan.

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

La configuración de nginx (`nginx/default.conf.template`) es una plantilla que la imagen completa al
arrancar con `envsubst`: los hosts de los servicios, el DNS y los proxies de confianza son variables de
entorno (`CREDIYA_*_UPSTREAM`, `CREDIYA_REAL_IP_FROM`), por lo que la misma imagen sirve en Docker Compose
y en Kubernetes. Sirve `/healthz` para las sondas, cachea como `immutable` solo los archivos con hash, y
responde `502`/`503`/`504` en JSON (`SERVICIO_NO_DISPONIBLE`) cuando un servicio no está disponible. El
detalle está en `infra/docker/README.md` y `infra/k8s/README.md`.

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
400, la navegación con aviso al enviar, los iconos por tipo y la fecha relativa. Los créditos suman la forma de
cada petición (incluida la `Idempotency-Key`), el talonario con un "hoy" fijo, la acumulación de páginas de
movimientos y el flujo de pago completo (éxito, 409, 422, reintento de red con la misma llave, diálogo que no se
cierra mientras viaja el pago). La bandeja del analista cubre la forma de cada petición, el filtro (incluida la
carrera entre dos cambios), el orden, el límite del 30 % (exactamente 30 % sí, 30,01 % no), aprobar (éxito, 422,
409), rechazar (motivo vacío, 501 caracteres, éxito, 400) y los diálogos que no se cierran mientras se envían.
Las animaciones se prueban por la decisión de qué es nuevo, y los cambios locales a Zard (rol del botón, foco de
las pestañas) tienen su propia prueba. Las pruebas HTTP usan
`provideHttpClientTesting()`: no hay red real.

## Diseño

Paleta de la marca aplicada con los tokens de Zard en `src/styles.css`: tinta `#10231C` (texto), cafetal
`#1E5B43` (primario), hoja `#DDEBE3` (superficies resaltadas), papel `#F7F8F6` (fondo), oro `#B7862B`
(acento decorativo, nunca texto) y cereza `#B4233C` (errores). Tipografía autoalojada: Archivo (titulares y
montos, con cifras tabulares) y Atkinson Hyperlegible Next (texto). El elemento distintivo es el **cupón** con
borde perforado (`shared/ui/cupon.ts`): lo usan la simulación, la próxima cuota y el resultado de un pago con
Openpay. El sello "Pagada" (`.sello-pagada`, en `styles.css`) marca la cuota ya pagada. Foco visible por
teclado en todo elemento interactivo, adaptado desde 360 px de ancho y con `prefers-reduced-motion` respetado.
El modo oscuro está fuera de alcance.

### Animaciones

Solo entra con animación lo que **es nuevo**, y con la `animate.enter` nativa de Angular (sin
`@angular/animations` ni librerías de movimiento): Angular agrega la clase CSS cuando el elemento nace y la
quita al terminar. Los fotogramas están en `src/styles.css` y solo usan `transform` y `opacity`, en 200–250 ms.

| Dónde | Clase | Cuándo anima |
|---|---|---|
| Cupón del simulador (`resultado-cupon.ts`) | `anim-aparece` | Solo la primera vez que hay resultado; mover los deslizadores recalcula, pero el bloque `@if` conserva su elemento y no vuelve a animarlo. |
| Notificaciones (`notificaciones-lista.ts`) | `anim-aparece` | Solo las que llegan con "Actualizar" y no estaban en la lista anterior. La primera carga no anima nada, y una actualización fallida no consume las novedades. |
| Sello "Pagada" del talonario (`cupon-cuota.ts`) | `anim-sello` | Solo el de la cuota que se acaba de pagar en esta sesión (`recienPagada` en el detalle del crédito). El sello vive girado -7°, así que el giro va dentro de los fotogramas. |
| Sello "Pagada" del resultado de un pago (`pago-resultado.ts`) | `anim-sello` | Cuando Openpay confirma que el pago fue aprobado. Es la única vista de esa pantalla que lleva sello. |

Todo está dentro de `@media (prefers-reduced-motion: no-preference)`: con `reduce` no hay animación alguna (no una
versión acortada), y además la regla global de la misma hoja anula transiciones y animaciones restantes. jsdom no
ejecuta animaciones, así que las pruebas revisan la **decisión** que queda en el DOM (`data-nueva`,
`data-sello-nuevo`, y que el elemento del cupón se reutiliza), no la clase que agrega Angular.

### De dónde salen `animate-in`, `fade-in-0` y `zoom-in-95`

Las clases `animate-in`, `fade-in-0`, `zoom-in-95` y los `@keyframes enter`/`exit` que usan los componentes de Zard
(diálogos, menús, avisos) los define el plugin `tailwindcss-animate`, cargado con `@plugin "tailwindcss-animate";`
en `src/styles.css` y declarado en `devDependencies` de `package.json` (no es una dependencia transitiva sin declarar).
Si se quitara el plugin, los diálogos y los menús seguirían funcionando pero aparecerían sin transición.
