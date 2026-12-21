# Pagos en línea con Openpay (modo de prueba)

Esta guía explica cómo pagar una cuota a través de Openpay, la pasarela de
pagos, en su ambiente de pruebas (*sandbox*). El cliente elige cómo pagar en la
página de pago de Openpay: tarjeta (crédito o débito), PSE (cuenta de ahorros o
corriente) o efectivo en una tienda. Cubre qué hace, cómo activarlo, cómo
probarlo y qué límites tiene.

## Qué hace y los dos modos

CrediYa paga las cuotas de dos maneras. Solo una está activa a la vez, y la
decide la variable `PAGOS_PASARELA`:

| Modo | Qué ocurre al pagar |
|---|---|
| `simulada` (por defecto) | El cliente confirma un diálogo y la cuota queda pagada. No interviene ninguna pasarela. |
| `openpay` | El cliente paga en la página de pago de Openpay Colombia, con tarjeta, PSE o efectivo en tienda. Es el *sandbox*: **no se mueve dinero real**. |

Cada modo rechaza el camino del otro con un error 409, para que nunca se pague
por una vía que no corresponde (ver [Referencia de la API](#referencia-de-la-api)).

### El flujo con Openpay

1. **Inicio.** El cliente pulsa «Pagar cuota» y luego «Continuar a Openpay».
   cartera crea un intento de pago y, en Openpay, un *checkout* (una página de
   pago). El identificador del intento viaja a Openpay como `order_id`.
2. **Página de pago de Openpay.** El navegador va a la página alojada por Openpay,
   donde el cliente elige el medio: «Pago con tarjeta», «PSE (Cuentas de ahorro y
   corriente)» o «Pago en tienda». Los datos de la tarjeta o de la cuenta se
   escriben allí: nunca pasan por CrediYa. CrediYa tampoco puede cambiar el
   aspecto de esa página.
3. **Retorno.** Tras un pago con tarjeta o PSE, Openpay devuelve al cliente a
   `<PAGOS_URL_RETORNO>/creditos/pagos/{intentoId}`. Con «Pago en tienda»,
   Openpay muestra su propio comprobante, con una referencia, y **no** devuelve
   al cliente a CrediYa.
4. **Confirmación de servidor a servidor.** La página de retorno le pide a cartera
   que confirme el intento. cartera consulta a Openpay, con su llave privada, los
   cobros que llevan ese `order_id` (`GET /charges?order_id=…`), y no confía en
   los parámetros de la URL de retorno. El reconciliador hace la misma consulta
   para los clientes que no volvieron (ver [El reconciliador](#el-reconciliador)).
5. **Pago aplicado una sola vez.** Si algún cobro se completó, cartera registra el
   pago de la cuota, el movimiento y el evento `pago.aplicado`. Confirmar dos
   veces, o a la vez, aplica el pago una sola vez.

### Plazos

Hay tres plazos distintos, y el arranque comprueba su orden:

| Plazo | Por defecto | Qué controla |
|---|---|---|
| `PAGOS_VIGENCIA_INTENTO` | `60m` | Cuánto queda abierta la página de pago. Es también el plazo para pagar en efectivo: Openpay lo muestra como «Paga antes de». |
| `PAGOS_VIGENCIA_PAGO_EN_CURSO` | `2h` | Lo máximo que CrediYa espera a que termine un pago en curso (por ejemplo, una referencia de efectivo o un PSE que el banco aún confirma). Debe ser **mayor** que `PAGOS_VIGENCIA_INTENTO`. |
| Ventana del reconciliador | `48h` | Hasta qué edad se revisa un intento. Debe superar en al menos 1 h a `PAGOS_VIGENCIA_PAGO_EN_CURSO`. |

Mientras hay un pago en curso, CrediYa no permite un segundo pago de la misma
cuota. Pasado `PAGOS_VIGENCIA_PAGO_EN_CURSO`, el intento se cierra como
`RECHAZADO` y el cliente puede empezar uno nuevo.

## Requisitos

- Una cuenta gratuita del *sandbox* de Openpay Colombia:
  <https://sandbox-dashboard.openpay.co>. Solo pide un nombre de proyecto, un
  correo, un teléfono y un área; no pide RUT, documentos de empresa ni cuenta
  bancaria.
- Dos datos que se copian desde el panel de esa cuenta:
  - el **identificador del comercio** (*merchant id*);
  - la **llave privada**, que empieza por `sk_`.

  No use la llave pública (`pk_`): no sirve aquí y el servicio no arranca con ella.

## Configuración

### Variables de entorno

| Variable | Por defecto | Qué hace |
|---|---|---|
| `PAGOS_PASARELA` | `simulada` | Modo de pago: `simulada` u `openpay`. |
| `OPENPAY_MERCHANT_ID` | vacío | Identificador del comercio. Obligatorio con `openpay`. |
| `OPENPAY_PRIVATE_KEY` | vacío | Llave privada (`sk_...`). Obligatoria con `openpay`. |
| `OPENPAY_PUBLIC_KEY` | vacío | Llave pública (`pk_...`), opcional: sin ella no se pueden guardar tarjetas (los endpoints de `/api/creditos/tarjetas` responden 409). cartera no arranca si empieza por `sk_`, es igual a la llave privada o no empieza por `pk_`. |
| `OPENPAY_URL_BASE` | `https://sandbox-api.openpay.co` | Dirección de la API. Debe empezar por `https://`, porque la llave viaja en cada petición. |
| `PAGOS_URL_RETORNO` | `http://localhost:8080` | Dirección pública del sitio, sin barra final. Openpay devuelve al cliente a `<PAGOS_URL_RETORNO>/creditos/pagos/{intentoId}`. cartera la arma en el servidor y nunca a partir de la petición, para evitar una redirección abierta. |
| `PAGOS_ESPERA_INTENTO_SIN_COBRO` | `60s` | Cuánto debe tener un intento pendiente **sin cobro** para que otra petición lo reemplace. Mientras sea más reciente puede estar esperando a Openpay. |
| `PAGOS_VIGENCIA_INTENTO` | `60m` | Cuánto queda abierta la página de pago, y también el plazo para pagar en efectivo. Pasado ese tiempo, si Openpay lo sigue reportando pendiente, el intento se cierra como vencido (`RECHAZADO`). |
| `PAGOS_VIGENCIA_PAGO_EN_CURSO` | `2h` | Lo máximo que se espera a que Openpay termine un pago en curso (efectivo en tienda, PSE). Pasado ese tiempo el intento se cierra como `RECHAZADO` y se puede pagar de nuevo. Debe ser mayor que `PAGOS_VIGENCIA_INTENTO`. |
| `PAGOS_RECONCILIACION_INTERVALO` | `60s` | Tiempo entre una pasada del reconciliador y la siguiente. |

Las duraciones se escriben con la sintaxis de Spring Boot, por ejemplo `30s`,
`2m` o `2h`. Docker Compose y Kubernetes no pasan hoy las variables de plazos
(`PAGOS_VIGENCIA_INTENTO`, `PAGOS_VIGENCIA_PAGO_EN_CURSO`): rigen sus valores por
defecto, salvo que se agreguen al entorno de cartera.

### Ajustes solo de Spring

Estos ajustes no tienen variable de entorno. Se cambian con las propiedades de
Spring (por ejemplo `CREDIYA_PAGOS_RECONCILIACION_LOTE=40` o el argumento
`--crediya.pagos.reconciliacion.lote=40`). Compose y Kubernetes no los exponen.

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `crediya.pagos.reconciliacion.habilitada` | `true` | Enciende el reconciliador. Apagarlo solo tiene sentido en pruebas. |
| `crediya.pagos.reconciliacion.edad-minima` | `2m` | Edad mínima de un intento para revisarlo: da tiempo a que el cliente vuelva por su cuenta. |
| `crediya.pagos.reconciliacion.ventana` | `48h` | Edad máxima de un intento para revisarlo. |
| `crediya.pagos.reconciliacion.lote` | `20` | Máximo de intentos que se revisan por pasada. |
| `crediya.pagos.openpay.dominio-correo-clientes` | `example.com` | Dominio con el que se arma el correo del cliente (ver [Correo del cliente](#correo-del-cliente)). |
| `crediya.pagos.openpay.tiempo-conexion` | `5s` | Tiempo máximo para conectar con Openpay. |
| `crediya.pagos.openpay.tiempo-lectura` | `20s` | Tiempo máximo de espera de la respuesta de Openpay. |

### Reglas que el arranque comprueba

cartera no arranca con una configuración que no puede funcionar. Cada mensaje
nombra el ajuste y nunca imprime un valor:

- En modo `openpay` son obligatorios `OPENPAY_MERCHANT_ID` y
  `OPENPAY_PRIVATE_KEY`; la llave debe empezar por `sk_`; y `OPENPAY_URL_BASE`
  debe empezar por `https://`.
- `PAGOS_VIGENCIA_PAGO_EN_CURSO` debe ser **mayor** que
  `PAGOS_VIGENCIA_INTENTO`.
- `crediya.pagos.reconciliacion.ventana` debe ser **mayor** que
  `PAGOS_VIGENCIA_INTENTO` y superar en al menos 1 h a
  `PAGOS_VIGENCIA_PAGO_EN_CURSO`. Si no, el reconciliador no llegaría a cerrar
  los intentos vencidos ni los pagos en curso abandonados.
- `PAGOS_ESPERA_INTENTO_SIN_COBRO`, `PAGOS_VIGENCIA_INTENTO`,
  `PAGOS_VIGENCIA_PAGO_EN_CURSO`, `PAGOS_RECONCILIACION_INTERVALO`, `edad-minima` y
  `ventana` deben ser mayores
  que cero, y `lote` también.
- `PAGOS_ESPERA_INTENTO_SIN_COBRO` debe ser **mayor** que los tiempos de
  conexión y de lectura de Openpay juntos (5 s + 20 s por defecto). El arranque
  solo comprueba que sea mayor que cero; el margen lo debe respetar quien cambie
  el valor. El valor por defecto (60 s) deja holgura. Si fuera menor, otra
  petición podría reemplazar un intento que todavía espera a Openpay y dejar un
  cobro sin registrar.

### Dónde van las llaves

Las llaves **nunca** se escriben en el repositorio, en un chat ni en un
registro. Van en:

- el archivo `.env` de la raíz, que Git ignora (Docker Compose y las ejecuciones
  desde el IDE lo leen); o
- el Secret de Kubernetes `crediya-secrets`.

Las variables que no son secretas (`PAGOS_PASARELA`, `PAGOS_URL_RETORNO` y el
resto) pueden ir en el mismo `.env`. En `.env` basta con las líneas:

```properties
OPENPAY_MERCHANT_ID=<su-merchant-id>
OPENPAY_PRIVATE_KEY=<su-llave-privada>
```

### Cambiar de modo con Docker Compose

Compose lee `PAGOS_PASARELA` del `.env` o del entorno del shell.

**Opción 1: dejarlo fijo en `.env`.** Agregue `PAGOS_PASARELA=openpay` y
recree cartera:

```powershell
docker compose --profile app up -d cartera
```

**Opción 2: solo para este arranque**, desde PowerShell, sin tocar `.env`:

```powershell
$env:PAGOS_PASARELA="openpay"; docker compose --profile app up -d cartera
```

La variable vive solo en esa sesión de PowerShell. Si abre otra ventana, vuelve
a regir el valor de `.env` (o `simulada`).

**Volver a `simulada`:** borre la línea de `.env` o póngala en `simulada`, quite
la variable de la sesión y recree cartera:

```powershell
Remove-Item Env:PAGOS_PASARELA -ErrorAction SilentlyContinue
docker compose --profile app up -d cartera
```

El navegador guarda en memoria el modo que le informó cartera hasta que se
recarga la página. Tras cambiar de modo, recargue (F5) antes de probar.

### Kubernetes

- **ConfigMap** `crediya-config` (`infra/k8s/base/kustomization.yaml`):
  - `PAGOS_PASARELA=simulada`;
  - `OPENPAY_URL_BASE=https://sandbox-api.openpay.co`.
- **Overlay `local`** (`infra/k8s/overlays/local/kustomization.yaml`):
  `PAGOS_URL_RETORNO=http://localhost:30080`, la dirección del NodePort de la web.
- **Overlay `ec2`** no define `PAGOS_URL_RETORNO`. Si activa Openpay allí, agregue
  esa clave al ConfigMap con la dirección pública del sitio.
- **Secret** `crediya-secrets`: las claves `OPENPAY_MERCHANT_ID` y
  `OPENPAY_PRIVATE_KEY`, que cartera recibe por `envFrom`. En
  `infra/k8s/secrets.env.example` están comentadas, porque solo se necesitan con
  `openpay`. Descoméntelas en su copia local `infra/k8s/secrets.env` (ignorada
  por Git) y cree el Secret como indica [`infra/k8s/README.md`](../infra/k8s/README.md).

Para activar Openpay en Kubernetes cambie `PAGOS_PASARELA` a `openpay` en el
ConfigMap (o en un parche del overlay) y reinicie el Deployment de cartera.

## Cómo probarlo

1. **Abra <http://localhost:8080>**, no `127.0.0.1`. La sesión vive en
   `sessionStorage`, que pertenece a un solo origen (`localhost` y `127.0.0.1`
   son orígenes distintos). Openpay devuelve al cliente a `PAGOS_URL_RETORNO`
   (por defecto `http://localhost:8080`), pero su entorno de pruebas cambia
   `localhost` por `127.0.0.1` en la dirección de retorno. El servidor web de
   CrediYa envía las visitas del navegador que llegan por `127.0.0.1` a la misma
   dirección en `localhost`, de modo que el cliente vuelve al origen donde está
   su sesión.
2. **Ingrese como cliente.** Las credenciales de demostración están en la tabla
   «Usuarios de demostración» del [README](../README.md#usuarios-de-demostración).
3. **Abra un crédito**, pulse «Pagar cuota» y luego «Continuar a Openpay». El
   diálogo explica las opciones de la página de pago y muestra el valor de la
   cuota y lo que Openpay cobrará.
4. **Elija cómo pagar** en la página de Openpay (ver abajo).
5. **Vuelva a CrediYa.** Tras una tarjeta o PSE, Openpay devuelve al cliente a la
   página de resultado.

### Probar cada opción en el *sandbox*

- **Tarjeta.** Openpay publica tarjetas aprobadas y rechazadas en
  <https://documents.openpay.co/pruebas>. Úselas con una fecha de vencimiento
  futura y un CVV de tres dígitos.
- **Efectivo («Pago en tienda»).** Openpay entrega una referencia y un
  comprobante propio, y no devuelve al cliente a CrediYa. En CrediYa, la cuota
  muestra el aviso «Tiene un pago en efectivo en curso…» con la fecha límite, y
  **no permite un segundo pago** hasta que Openpay termine ese cobro o pase
  `PAGOS_VIGENCIA_PAGO_EN_CURSO`.
- **PSE y pagar una referencia de efectivo en el *sandbox*.** CrediYa **no ha
  verificado** cómo completa el *sandbox* de Openpay estos pagos, así que esta
  guía no da pasos para ellos. Consulte la documentación de Openpay.

### Qué muestra la página de resultado

La página `/creditos/pagos/{intentoId}` confirma el pago al abrirse y muestra:

| Situación | Lo que ve el cliente |
|---|---|
| Consultando | «Estamos confirmando su pago con Openpay…» |
| Aprobado | «Su pago fue aprobado», con la cuota y el valor, y un botón para ver el crédito. Si la cuota ya estaba pagada, añade un aviso «Tenga en cuenta» (ver [Confirmación](#confirmación)). |
| Pendiente, página de pago abierta | «Su pago todavía no se completó», con el último error de Openpay si lo hay. La página consulta sola hasta 3 veces, cada 3 s. Después ofrece «Verificar de nuevo» y «Volver a la página de pago». |
| Pendiente, pago en curso | «Su pago está en curso», con el aviso de Openpay (por ejemplo, el plazo para pagar en tienda). Consulta igual, pero no ofrece volver a la página de pago. |
| Rechazado | «El pago no fue aprobado.», con el motivo si lo hay. La cuota sigue pendiente. |
| Fallido | «No se pudo completar el pago.» |
| No existe | «No encontramos ese intento de pago.» (también si el intento es de otro cliente) |
| Sin Openpay | «No pudimos comunicarnos con Openpay en este momento.», con «Verificar de nuevo». |
| Sin servidor | «No pudimos comunicarnos con el servidor…», con «Verificar de nuevo». |
| Modo simulado | «El pago en línea no está disponible». |

### Probar una tarjeta rechazada

Pague con una tarjeta rechazada de la lista de Openpay. El intento queda
`RECHAZADO`, la página muestra «El pago no fue aprobado.» y la cuota sigue sin
pagar. El cliente vuelve al crédito, pulsa de nuevo «Pagar cuota» y cartera crea
un intento nuevo.

## Cómo funciona, en breve

### Redondeo a pesos enteros

Openpay Colombia rechaza los montos con decimales (HTTP 400 «Amount invalid»).
CrediYa cobra el valor **redondeado hacia arriba al peso entero**, es decir, como
máximo 0,99 COP más que la cuota, para que el cobro siempre cubra la deuda. La
cuota se registra con su valor exacto. El diálogo de pago muestra ambos valores
y, si hay centavos, un aviso del redondeo.

### Correo del cliente

Openpay exige un correo para el cliente y el token de sesión no lo trae. cartera
lo arma como `<clienteId>@<dominio>`, con `example.com` como dominio por defecto
(reservado por la RFC 2606: nunca recibe correo real), y envía el cobro con
`send_email=false`. Es una limitación de la demostración.

### Confirmación

- cartera consulta el cobro en Openpay fuera de cualquier transacción y aplica el
  resultado en una sola transacción, con la fila del intento bloqueada y
  revisada de nuevo. Por eso confirmar es idempotente.
- Los intentos que ya terminaron (`APROBADO`, `RECHAZADO`, `FALLIDO`) se devuelven
  tal cual, sin consultar a Openpay.
- Si Openpay aprueba un cobro pero la cuota ya estaba pagada (por ejemplo, con el
  pago simulado antes de cambiar de modo), el pago no se aplica dos veces. El
  intento queda `APROBADO` con un `motivo` que avisa de que **el cobro necesita
  una devolución manual**, y cartera registra una advertencia.

### Reutilizar un intento pendiente

Si el cliente vuelve a pulsar «Pagar cuota» y ya hay un intento pendiente con
cobro, cartera consulta primero a Openpay:

- cobro pagado: el intento queda `APROBADO` y no se pide otra página de pago;
- sin cobros, o solo cobros fallidos o cancelados, y dentro de su vigencia: se
  reutiliza la misma página de pago (el cliente puede reintentar en ella);
- pago en curso (efectivo o PSE): la respuesta es `PENDIENTE` **sin** `urlPago` y
  con un `motivo` que lo explica; no se permite un segundo pago;
- cobro revertido, o intento vencido: el intento se cierra y se crea uno nuevo.

### El reconciliador

Cubre al cliente que nunca volvió, por ejemplo porque cerró la pestaña antes de
la redirección. Corre solo en modo `openpay`.

- Cada `PAGOS_RECONCILIACION_INTERVALO` (60 s) revisa los intentos pendientes
  cuya edad está entre `edad-minima` (2 min) y `ventana` (48 h), hasta `lote` (20)
  por pasada, los más antiguos primero.
- Aplica los cobros completados y cierra los revertidos.
- Cierra como vencidos (`RECHAZADO`) los que superan `PAGOS_VIGENCIA_INTENTO`
  (60 min) sin pago en curso.
- Cierra como `RECHAZADO` los pagos en curso que superan
  `PAGOS_VIGENCIA_PAGO_EN_CURSO` (2 h), para que una referencia de efectivo
  abandonada no bloquee la cuota para siempre.
- El fallo de un intento no detiene la pasada.

## Referencia de la API

Los tres endpoints son solo para el rol CLIENTE.

| Método y ruta | Qué hace | Respuesta |
|---|---|---|
| `GET /api/creditos/pagos/pasarela` | Indica el modo activo. | `200` con `{"pasarela": "simulada"}` u `{"pasarela": "openpay"}` |
| `POST /api/creditos/{id}/cuotas/{numero}/pago-en-linea` | Inicia el pago de una cuota. Sin cuerpo. Repetirlo devuelve el mismo intento mientras siga pendiente. | `200` con el intento |
| `POST /api/creditos/pagos/intentos/{intentoId}/confirmacion` | Confirma el intento con Openpay y, si se completó, aplica el pago. Es seguro repetirlo. | `200` con el intento |

Las dos últimas devuelven el mismo JSON:

```json
{
  "intentoId": "…",
  "creditoId": "…",
  "numeroCuota": 3,
  "valor": 519348.94,
  "estado": "PENDIENTE",
  "urlPago": "https://…",
  "motivo": null
}
```

| `estado` | Significado | `urlPago` | `motivo` |
|---|---|---|---|
| `PENDIENTE` | El cliente aún no pagó, o hay un pago en curso. | Presente si la página de pago sigue abierta; nulo si hay un pago en curso. | Con URL: el último error de Openpay si el cliente lo intentó, o nulo. Sin URL: el aviso del pago en curso. |
| `APROBADO` | El pago se aplicó a la cuota. | Nulo. | Solo si la cuota ya estaba pagada (devolución manual). |
| `RECHAZADO` | El cobro se revirtió, o el intento venció o superó el plazo del pago en curso. | Nulo. | Razón del rechazo o del vencimiento, si la hay. |
| `FALLIDO` | No se pudo crear el cobro en Openpay. | Nulo. | Razón, si la hay. |

`urlPago` solo se devuelve mientras el intento está `PENDIENTE` y la página de pago
sigue abierta. Con un pago en curso (efectivo, PSE) es nulo y el `motivo` lo
explica; por ejemplo: «Tiene un pago en efectivo en curso. Puede pagarlo en una
tienda hasta el 21 de diciembre a las 6:58 p. m.» o «Tiene un pago en curso.
Espere unos minutos a que se confirme y vuelva a consultar.»

### Errores

Todos usan el formato `{"codigo": "…", "mensaje": "…", "detalles": []}`.

| HTTP | `codigo` | Cuándo |
|---|---|---|
| 404 | `CREDITO_NO_ENCONTRADO` | El crédito no existe o es de otro cliente; también el intento inexistente o de otro cliente. |
| 404 | `CUOTA_NO_ENCONTRADA` | El crédito no tiene una cuota con ese número. |
| 409 | `CUOTA_YA_PAGADA` | La cuota ya fue pagada. |
| 409 | `ESTADO_INVALIDO` | El crédito ya está pagado por completo. |
| 409 | `PAGO_EN_CURSO` | Ya se está preparando un pago para esa cuota (por ejemplo, un doble clic). |
| 409 | `PAGO_EN_LINEA_DESHABILITADO` | El modo activo es `simulada`. |
| 409 | `PAGO_SIMULADO_DESHABILITADO` | El modo activo es `openpay` y se intentó el pago simulado. |
| 409 | `INTENTO_PAGO_ESTADO_INVALIDO` | Transición no válida para el estado del intento. |
| 422 | `CUOTA_FUERA_DE_ORDEN` | Hay una cuota anterior pendiente: las cuotas se pagan en orden. |
| 503 | `PASARELA_NO_DISPONIBLE` | Openpay no respondió o devolvió un error. |

## Límites conocidos y trabajo futuro

- **Sin webhooks.** Openpay avisaría de cada cobro, pero necesita una URL pública
  con HTTPS. Hoy la confirmación depende del retorno del cliente y del
  reconciliador.
- **Tiempo de lectura agotado tras crear el cobro.** Si Openpay crea el cobro pero
  la respuesta no llega a tiempo, el intento queda `FALLIDO` y el cobro queda sin
  seguimiento. Es raro. Se puede encontrar en el panel de Openpay buscando por
  `order_id`, que es el UUID del intento.
- **Pagar una página vencida.** Si el cliente paga más tarde la página de pago de
  un intento ya vencido, queda un cobro que ningún intento sigue.
- **Pago confirmado tarde.** Un pago que Openpay confirma después de
  `PAGOS_VIGENCIA_PAGO_EN_CURSO` no se aplica automáticamente: el intento ya se
  cerró y hace falta una revisión manual en el panel de Openpay.
- **Medios de pago.** Openpay no ofrece Nequi ni Daviplata. Bre-B requiere que el
  soporte de Openpay habilite los cobros con QR. CrediYa no puede cambiar el
  aspecto de la página de Openpay.
- **El monto cobrado no se compara** con el valor de la cuota.
- **Fuera de alcance:** devoluciones, pagos parciales y mostrar en CrediYa la referencia de efectivo (la muestra Openpay).
- **Sin verificar:** cómo completa el *sandbox* los pagos con PSE y las referencias de efectivo.
- **El modo se guarda en el navegador** hasta que se recarga la página.
- **El reconciliador revisa primero los 20 intentos más antiguos.** Con Openpay
  caído mucho tiempo, los más nuevos esperan hasta que los viejos venzan.
- **Correo ficticio** (`<clienteId>@example.com`): limitación de la demostración.
- **La redirección de `127.0.0.1` a `localhost` solo cubre cargas de página del
  navegador** (cabecera `Sec-Fetch-Mode: navigate`). Las llamadas a `/api`, curl,
  JMeter y la sonda de salud no se redirigen. Tampoco se reescriben otros hosts.

## Problemas frecuentes

- **503 `PASARELA_NO_DISPONIBLE`.** Revise las llaves, `OPENPAY_URL_BASE` y la red.
  El registro de cartera muestra solo el estado HTTP, `error_code`, `description`
  y `request_id` de Openpay, nunca las llaves.
- **cartera no arranca en modo `openpay`.** Faltan `OPENPAY_MERCHANT_ID` o
  `OPENPAY_PRIVATE_KEY`, o la llave no empieza por `sk_`. El mensaje nombra el
  ajuste y nunca imprime un valor.
- **409 `PAGO_SIMULADO_DESHABILITADO`.** Openpay está activo; el pago simulado se
  rechaza. Recargue la página para que el navegador conozca el modo.
- **409 `PAGO_EN_LINEA_DESHABILITADO`.** El modo es `simulada`.
- **409 `PAGO_EN_CURSO`.** Fue un doble clic o una petición simultánea. Espere unos
  segundos y reintente.
- **La sesión se perdió al volver de Openpay.** El servidor web envía a
  `localhost` las visitas que llegan por `127.0.0.1`. Si la página aún pide
  ingresar, el cliente inició sesión desde otra dirección, o en otra ventana u
  otro navegador. Ingrese desde `http://localhost:8080` y repita el pago.
