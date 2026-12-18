# Componentes de Zard UI (`shared/components`)

Esta carpeta contiene **copias** de componentes de [Zard UI](https://zardui.com), una librería al estilo de
shadcn/ui para Angular. No se instalan como dependencia: el CLI copia el código fuente al proyecto y desde
ese momento es parte de la aplicación (se puede leer y modificar). Por eso estos archivos **no llevan los
comentarios del resto del código**: son código de librería, tal como lo genera el CLI.

Equivalente en React: es la carpeta `components/ui` de shadcn/ui.

## Cómo se agregan o se actualizan

```bash
npx zard-cli@latest add <nombre>        # copia un componente (y sus dependencias internas)
```

- Se agregan solo los componentes que las pantallas usan (nunca `--all`).
- No usar `--overwrite` sobre componentes ya copiados si se les hicieron cambios locales: pisaría esos cambios.
- Las ayudas comunes que el CLI copia están en `shared/core/` (directivas, plugins de eventos, `provideZard()`)
  y `shared/utils/` (por ejemplo `mergeClasses`, que une clases de Tailwind sin conflictos).
- El tema (colores, radio, fuentes) no vive aquí: está en `src/styles.css` como variables CSS (`--primary`,
  `--background`...). Cambiar la paleta no exige tocar estos componentes.

## Qué hay

| Carpeta | Para qué se usa en CrediYa |
|---|---|
| `alert` | Errores de formulario y avisos (credenciales inválidas, límite de simulaciones) |
| `alert-dialog` | Confirmación del pago de una cuota (`features/creditos/components/pago-dialogo.ts`) y de la aprobación de una solicitud (`features/analista/components/aprobar-dialogo.ts`) |
| `dialog` | Formulario del motivo de rechazo (`features/analista/components/rechazo-dialogo.ts`) |
| `textarea` | Campo "Motivo del rechazo" |
| `avatar` | Iniciales del usuario en la barra superior |
| `badge` | Estado de las solicitudes y de los créditos (`shared/ui/estado-solicitud-badge.ts`, `estado-credito-badge.ts`) |
| `breadcrumb` | Migas de pan de la barra superior |
| `button` | Todos los botones y enlaces con aspecto de botón |
| `card` | Tarjetas de formularios y paneles |
| `dropdown` | Menú de usuario ("Cerrar sesión") |
| `empty` | Estados vacíos (sin solicitudes, sin notificaciones) y pantallas provisionales |
| `field` | Etiqueta, campo y mensaje de error de los formularios |
| `input`, `input-group` | Campos de texto y el campo de monto con prefijo `$` |
| `progress` | Cuotas pagadas de cada crédito en "Mis créditos" |
| `separator` | Divisor vertical de la barra superior |
| `sidebar` | Barra lateral de la zona autenticada |
| `skeleton` | Marcadores de posición mientras carga el resultado |
| `slider` | Deslizadores de monto y plazo |
| `sonner` | Avisos temporales (toasts) |
| `table` | Tabla de amortización y lista de solicitudes |
| `toggle`, `toggle-group` | Selector Tabla / Gráfico del simulador y filtro de estado de la bandeja del analista (`toggle` lo necesita `toggle-group`) |
| `tabs` | Pestañas "Cuotas" y "Movimientos" del detalle de un crédito |
| `tooltip` | Lo usa la barra lateral cuando está contraída |

## Lo que Zard no trae y se escribió aparte (`shared/ui`)

- **Cupón con borde perforado** y **gráfico de saldo**: no existen en Zard. El componente `chart` de Zard se
  apoya en Apache ECharts (cientos de kilobytes) y no se usó: el gráfico es un SVG propio de pocas líneas.
- **Pipe de dinero**, **encabezado de página** y **marca**: piezas pequeñas propias, compuestas con clases de
  Tailwind y los tokens del tema.
- **Badge de estado de solicitud** y **de crédito** (componen el `badge` de Zard) y **fecha relativa** (un `<time>`
  con la fecha exacta al pasar el cursor): moléculas propias en `shared/ui`.
- **Cupón compacto de cuota** (`features/creditos/components/cupon-cuota.ts`): la versión pequeña del cupón para
  el talonario, con el mismo lenguaje de borde perforado y el sello "Pagada".

Componentes agregados en la tarea T5c con `npx zard-cli@latest add tabs progress alert-dialog` y en la T5d con
`npx zard-cli@latest add dialog textarea -y` (`table` y `toggle-group` ya existían; no se usó `--all` ni
`--overwrite`).

## Cambios locales sobre el código copiado

Estos archivos se modificaron a mano después de copiarlos, así que `zard-cli add --overwrite` **no** debe
ejecutarse sobre ellos (pisaría el cambio). Cada edición está marcada con el comentario `Local edit (CrediYa)`.

| Archivo | Cambio | Por qué |
|---|---|---|
| `tabs/tabs.component.ts` | La salida `zTabChange` pasó de `protected` a pública. | El contenedor del detalle de un crédito la enlaza (`(zTabChange)`) para pedir los movimientos la primera vez que se abre su pestaña; una salida `protected` no se puede enlazar desde otra plantilla. |
| `sidebar/sidebar.component.ts` | El atajo Ctrl/Cmd+B del `z-sidebar-provider` solo actúa si hay un `z-sidebar` dentro y si el evento no viene de un destino editable: `input`, `textarea`, `select`, `[role="textbox"]` o cualquier elemento editable (`isContentEditable`, que incluye `contenteditable="plaintext-only"`, y sus hijos). | El proveedor está siempre montado (para que el `<router-outlet>` no se mueva). Sin el cambio, bloqueaba el Ctrl+B del navegador en las páginas públicas y mientras se escribe. Prueba: `sidebar/sidebar-atajo.spec.ts`. |
| `dialog/dialog.component.ts` | La misma entrada `zPreventClose` que el alert-dialog (también oculta el botón "x" de la esquina mientras es `true`). | El diálogo del motivo de rechazo no debe cerrarse mientras la petición viaja. Lo usa `features/analista/components/rechazo-dialogo.ts`; prueba en `bandeja-page.spec.ts`. |
| `dialog/dialog-panel.component.ts` | El texto solo para lectores del botón de cierre, "Close", pasó a "Cerrar". | Texto en inglés visible para lectores de pantalla. |
| `alert-dialog/alert-dialog.component.ts` | Entrada nueva `zPreventClose` (booleano): mientras es `true`, `requestClose()` no hace nada, así que Escape, el clic en el fondo y `z-alert-dialog-close` no cierran el diálogo. Cerrarlo desde el contenedor (`zVisible`) sigue funcionando. | El diálogo de pago no debe cerrarse mientras la petición viaja (se perdería de vista el resultado). Lo usa `features/creditos/components/pago-dialogo.ts`; prueba en `credito-detalle-page.spec.ts`. |

## Textos en inglés de la librería

Algunos textos accesibles internos de Zard vienen en inglés (por ejemplo la etiqueta "Close Sidebar" del fondo
del menú móvil). Al ser código copiado se dejaron como están; los textos visibles y los `aria-label` que
escribe la aplicación sí están en español.
