# Pagos en línea con Openpay (modo de prueba)

Esta guía explica cómo pagar una cuota a través de Openpay, la pasarela de
pagos, en su ambiente de pruebas (*sandbox*). El cliente elige cómo pagar en la
página de pago de Openpay: tarjeta (crédito o débito), PSE (cuenta de ahorros o
corriente) o efectivo en una tienda, o paga con una tarjeta que guardó antes en
«Mis tarjetas». Cubre qué hace, cómo activarlo, cómo probarlo y qué límites
tiene.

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

1. **Inicio.** El cliente pulsa «Pagar cuota» y luego «Continuar a Openpay»
   (si tiene tarjetas guardadas, antes elige «Otro medio de pago»).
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

  No use la llave pública (`pk_`) como llave privada: el servicio no arranca con
  ella. La llave pública solo se usa, aparte, para guardar tarjetas (ver
  [Tarjetas guardadas](#tarjetas-guardadas)).

## Configuración

### Variables de entorno

| Variable | Por defecto | Qué hace |
|---|---|---|
| `PAGOS_PASARELA` | `simulada` | Modo de pago: `simulada` u `openpay`. |
| `OPENPAY_MERCHANT_ID` | vacío | Identificador del comercio. Obligatorio con `openpay`. |
| `OPENPAY_PRIVATE_KEY` | vacío | Llave privada (`sk_...`). Obligatoria con `openpay`. |
| `OPENPAY_PUBLIC_KEY` | vacío | Llave pública (`pk_...`), opcional: sin ella no se pueden guardar tarjetas (ver [Tarjetas guardadas](#tarjetas-guardadas)). cartera no arranca si empieza por `sk_`, es igual a la llave privada o no empieza por `pk_`. |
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
- Si `OPENPAY_PUBLIC_KEY` no está en blanco (en cualquier modo), no puede empezar
  por `sk_` ni ser igual a la llave privada, y debe empezar por `pk_`.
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
OPENPAY_PUBLIC_KEY=<su-llave-publica>
```

La tercera línea solo hace falta para guardar tarjetas (ver
[Tarjetas guardadas](#tarjetas-guardadas)).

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
- **Overlay `ec2`** (`infra/k8s/overlays/ec2/kustomization.yaml`):
  `PAGOS_PASARELA=openpay` y `PAGOS_URL_RETORNO` con el link público con https
  ([`ec2.md`](ec2.md), paso 10).
- **Secret** `crediya-secrets`: las claves `OPENPAY_MERCHANT_ID`,
  `OPENPAY_PRIVATE_KEY` y, para guardar tarjetas, `OPENPAY_PUBLIC_KEY`, que
  cartera recibe por `envFrom`. En
  `infra/k8s/secrets.env.example` están comentadas, porque solo se necesitan con
  `openpay`. Descoméntelas en su copia local `infra/k8s/secrets.env` (ignorada
  por Git) y cree el Secret como indica [`infra/k8s/README.md`](../infra/k8s/README.md).

Para activar Openpay en Kubernetes cambie `PAGOS_PASARELA` a `openpay` en el
ConfigMap (o en un parche del overlay) y reinicie el Deployment de cartera.

**Llaves en EC2.** No se copian a mano en el servidor: se guardan como secretos del
entorno `ec2` de GitHub y *Deploy EC2* las agrega a `crediya-secrets`. Este comando
las toma de su `.env` sin mostrarlas (necesita GitHub CLI, `gh`, con la sesión
iniciada; ejecútelo en la raíz del repositorio):

```powershell
'OPENPAY_MERCHANT_ID','OPENPAY_PRIVATE_KEY','OPENPAY_PUBLIC_KEY' | ForEach-Object { $l = Select-String -Path .env -Pattern "^\s*$_\s*=\s*(\S.*?)\s*$" | Select-Object -Last 1; if ($l) { $l.Matches[0].Groups[1].Value.Trim("'`"") | gh secret set $_ --env ec2 } else { "Falta $_ en el archivo .env" } }
```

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
3. **Abra un crédito**, pulse «Pagar cuota» y luego «Continuar a Openpay» (si
   tiene tarjetas guardadas, elija antes «Otro medio de pago»). El diálogo
   muestra lo que Openpay cobrará y, si hay centavos, el valor de la cuota.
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

La página `/creditos/pagos/{intentoId}` confirma el pago al abrirse y muestra el
resultado en un cupón como el de la cuota por pagar: arriba, el resultado; en el
centro, la cuota y su valor; abajo, el botón con lo que se puede hacer.

| Situación | Lo que ve el cliente |
|---|---|
| Consultando | «Confirmando su pago…» |
| Aprobado | «Su pago fue aprobado», con el valor, la cuota y el sello «Pagada», y un botón para ver el crédito. Si la cuota ya estaba pagada, añade un aviso «Tenga en cuenta» (ver [Confirmación](#confirmación)). |
| Pendiente, página de pago abierta | «Su pago todavía no se completó», con el último error de Openpay si lo hay. La página consulta sola hasta 3 veces, cada 3 s. Después ofrece «Verificar de nuevo» y «Volver a la página de pago». |
| Pendiente, pago en curso | «Su pago está en curso», con el aviso de Openpay (por ejemplo, el plazo para pagar en tienda). Consulta igual, pero no ofrece volver a la página de pago. |
| Rechazado | «El pago no fue aprobado», con el motivo si lo hay. No afirma que la cuota siga pendiente, porque pudo pagarse después con otro intento (por ejemplo, con una tarjeta guardada). |
| Fallido | «No se pudo completar el pago», con el motivo si lo hay. |
| No existe | «No encontramos ese intento de pago» (también si el intento es de otro cliente). |
| Sin Openpay | «No pudimos comunicarnos con Openpay», con «Verificar de nuevo». |
| Sin servidor | «No pudimos comunicarnos con el servidor», con «Verificar de nuevo». |
| Modo simulado | «El pago en línea no está disponible». |

### Probar una tarjeta rechazada

Pague con una tarjeta rechazada de la lista de Openpay. El intento queda
`RECHAZADO`, la página muestra «El pago no fue aprobado» y la cuota sigue sin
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

Si en lugar de «Otro medio de pago» el cliente elige una **tarjeta guardada** y
la cuota tiene la página de pago abierta, cartera no la reutiliza: la cierra en
Openpay, vuelve a preguntar por los cobros y, si nadie pagó, cierra el intento
como `RECHAZADO` («La página de pago se cerró porque eligió pagar con una tarjeta
guardada.») y cobra la tarjeta en un intento nuevo. Si apareció un pago, responde
con ese pago y no cobra la tarjeta. Solo si Openpay no permite cerrar la página y
el intento sigue abierto responde 409 `PAGINA_DE_PAGO_ABIERTA`.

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

## Tarjetas guardadas

Además de la página de pago de Openpay, el cliente puede guardar una tarjeta en
la página «Mis tarjetas» (menú lateral, solo rol CLIENTE) y pagar una cuota con
ella sin pasar por la página de Openpay. Solo existe en modo `openpay` y con
`OPENPAY_PUBLIC_KEY` configurada.

### Cómo se guarda una tarjeta

1. El cliente escribe la tarjeta en un formulario de CrediYa. Esos campos no se
   envían a CrediYa: los lee **Openpay.js**, el script de Openpay, que los manda
   directamente desde el navegador a Openpay.
2. Openpay responde con un **token**: un código de un solo uso que representa la
   tarjeta sin revelarla.
3. El navegador envía a cartera solo el identificador del token y el
   identificador de sesión del dispositivo (`deviceSessionId`, que Openpay usa
   contra el fraude). cartera **nunca recibe** el número, el vencimiento ni el
   CVV.
4. cartera crea una sola vez al cliente en Openpay (con su identificador de
   CrediYa como `external_id`) y guarda la tarjeta en ese cliente usando el
   token.
5. Si el cliente ya tenía una tarjeta con la misma marca, terminación y
   vencimiento, cartera borra la nueva y responde `TARJETA_YA_GUARDADA`. Openpay
   documenta un error para ese caso (2002), pero su sandbox aceptó la misma
   tarjeta dos veces.

En su base de datos cartera conserva únicamente el vínculo entre el cliente de
CrediYa y su cliente en Openpay (tabla `clientes_pasarela`). Las tarjetas **no**
se copian: se consultan en Openpay cada vez, hasta 10. Toda llamada pasa por el
cliente de Openpay de quien inició sesión, así que nadie puede ver, borrar ni
cobrar las tarjetas de otro.

Si la base de datos no tiene ese vínculo, al listar las tarjetas cartera busca al
cliente en Openpay por su `external_id` y lo registra. Por eso dos instalaciones
con las mismas llaves (por ejemplo, su PC y EC2) muestran a cada cliente las
mismas tarjetas.

### Configuración

La llave pública (`pk_...`) está en el mismo panel de Openpay que el
identificador del comercio y la llave privada. Agréguela al `.env`, o al Secret
`crediya-secrets` en Kubernetes (ver [Dónde van las llaves](#dónde-van-las-llaves)):

```properties
OPENPAY_PUBLIC_KEY=<su-llave-publica>
```

- Sin ella, guardar tarjetas no está disponible: la página dice «Guardar tarjetas
  no está disponible en este ambiente.» y los endpoints responden 409.
- Es pública porque el navegador la usa con Openpay.js, pero el arranque
  rechaza una llave que empiece por `sk_`, una igual a la llave privada y una no
  vacía que no empiece por `pk_`. Los mensajes de error nunca imprimen llaves.
- Tras editar `.env`, recree cartera para que lea el valor:

  ```powershell
  $env:PAGOS_PASARELA="openpay"; docker compose --profile app up -d cartera
  ```

  (Si `PAGOS_PASARELA=openpay` ya está en `.env`, basta
  `docker compose --profile app up -d cartera`.)
- Nunca pegue llaves en chats, tickets ni commits.

### Los endpoints

Todos son solo para el rol CLIENTE.

| Método y ruta | Qué hace | Respuesta |
|---|---|---|
| `GET /api/creditos/pagos/pasarela` | El campo `tarjetas` trae `{merchantId, llavePublica, sandbox}` solo en modo `openpay` con la llave pública; en otro caso es `null`. | `200` |
| `GET /api/creditos/tarjetas` | Lista las tarjetas guardadas (hasta 10), consultándolas en Openpay. Cada una trae `id`, `marca`, `terminacion`, `titular`, `mesVencimiento`, `anioVencimiento`, `banco` y `tipo`. | `200` |
| `POST /api/creditos/tarjetas` | Guarda una tarjeta. Cuerpo: `{"tokenId": "…", "deviceSessionId": "…"}`. | `201` con la tarjeta |
| `DELETE /api/creditos/tarjetas/{tarjetaId}` | Borra una tarjeta. | `204` |
| `POST /api/creditos/{creditoId}/cuotas/{numeroCuota}/pago-con-tarjeta` | Paga una cuota con una tarjeta guardada. Cuerpo: `{"tarjetaId": "…", "deviceSessionId": "…"}`. | `200` con el mismo JSON del intento (ver [Referencia de la API](#referencia-de-la-api)) |

Errores de estos endpoints, con el formato de [Errores](#errores):

| HTTP | `codigo` | Mensaje y cuándo |
|---|---|---|
| 409 | `TARJETAS_NO_DISPONIBLES` | «Guardar tarjetas no está disponible en este ambiente.» Modo `simulada` o sin llave pública. |
| 409 | `TARJETA_YA_GUARDADA` | «Esta tarjeta ya está guardada.» El cliente ya tiene una con la misma marca, terminación y vencimiento. |
| 409 | `TARJETAS_LIMITE` | «Ya tiene 10 tarjetas guardadas. Borre una para guardar otra.» |
| 409 | `PAGINA_DE_PAGO_ABIERTA` | «Openpay no permitió cerrar la página de pago que esta cuota tiene abierta. Elija «Otro medio de pago» para terminar el pago allí, o intente de nuevo después del …» Solo si, al pagar con una tarjeta guardada, Openpay no cierra la página. No se cobra la tarjeta, porque el cliente aún podría pagar en la página. |
| 409 | `PAGO_EN_CURSO` | «Ya se está preparando un pago para esta cuota. Intente de nuevo en unos segundos.» Rara vez (ver [Seguridad del dinero](#seguridad-del-dinero)). |
| 422 | `TARJETA_NUMERO_INVALIDO` | «El número de la tarjeta no es válido.», o «Esta tarjeta no se puede usar en este ambiente.» |
| 422 | `TARJETA_VENCIDA` | «La tarjeta está vencida.» |
| 422 | `TARJETA_CVV_INVALIDO` | «El código de seguridad de la tarjeta no es válido.» |
| 422 | `TARJETA_RECHAZADA` | «El banco no aceptó la tarjeta. Pruebe con otra o consulte con su banco.» |
| 422 | `TARJETA_TOKEN_INVALIDO` | «No se pudo leer la tarjeta. Escríbala de nuevo e intente otra vez.» |
| 404 | `TARJETA_NO_ENCONTRADA` | «No se encontró la tarjeta.» No existe, es de otro cliente, o el cliente no ha guardado ninguna. |
| 503 | `PASARELA_NO_DISPONIBLE` | «La pasarela de pagos no está disponible en este momento. Intente de nuevo en unos minutos.» |

Los errores de la cuota (`CREDITO_NO_ENCONTRADO`, `CUOTA_YA_PAGADA`,
`CUOTA_FUERA_DE_ORDEN`…) son los de la tabla de [Errores](#errores).

### Pagar con una tarjeta guardada

1. En el diálogo de pago, las tarjetas guardadas son opciones (la primera viene
   elegida) y la última, «Otro medio de pago», lleva a la página de Openpay. Hay
   un solo botón principal: «Pagar $X» o «Continuar a Openpay». Sin tarjetas
   guardadas o sin la llave pública solo se ofrece «Continuar a Openpay».
2. Si la cuota tiene una página de pago abierta, cartera la cierra primero (ver
   [Reutilizar un intento pendiente](#reutilizar-un-intento-pendiente)). Después
   comprueba que la tarjeta esté en la lista de tarjetas del cliente en Openpay,
   vuelve a comprobar que la cuota siga sin pagar, crea un intento y cobra la
   tarjeta. El valor es el mismo redondeado al peso que muestra el botón. La
   tarjeta se busca en la lista porque la consulta de una sola tarjeta
   (`GET /customers/{id}/cards/{tarjeta}`) responde 404 con el error 1005 en
   Openpay Colombia aunque la tarjeta exista (se comprobó en el *sandbox*: la
   lista la mostraba y el cobro funcionaba).
3. La respuesta es el JSON del intento:
   - `APROBADO`: se cierra el diálogo, aparece un aviso y se recarga el crédito.
   - `PENDIENTE` con `urlPago`: el banco pide **3D Secure**; el navegador va a esa
     dirección (solo `https`) y, al terminar, vuelve a la página de resultado.
   - `PENDIENTE` sin `urlPago`: el cobro aún no termina (o se está confirmando);
     el cliente va a la página de resultado, que consulta sola.
   - `RECHAZADO`: el motivo se muestra en el diálogo (por ejemplo, fondos
     insuficientes) y la cuota sigue pendiente.

### Seguridad del dinero

Cobrar una tarjeta es el paso que no se puede deshacer, así que cartera lo
protege así:

- **Una página abierta se cierra antes de cobrar.** El orden es: cerrar la
  página, volver a preguntar por los cobros y, solo si no hay ninguno, cobrar la
  tarjeta. Con la página cerrada no puede empezar un cobro nuevo, así que un pago
  que entró justo antes del cierre ya se ve en esa segunda consulta. Como el
  cierre toma varias llamadas, también se vuelve a leer el crédito: si la cuota
  se pagó mientras tanto, no se cobra.
- **Se cierra como `expired`, no como `cancelled`.** Con `cancelled` la página se
  cierra para las visitas nuevas, pero una pestaña antigua que ya estaba en el
  último paso todavía puede abrir un cobro. En el *sandbox* se vio un cobro de
  tarjeta `charge_pending` y uno en tienda `in_progress` en páginas canceladas.
  Eso permitiría cobrar dos veces. La operación
  (`PUT …/checkouts/{id}?status=expired`) no está en la documentación de
  Openpay; existe en sus SDK oficiales de Node y .NET.
- **Primero se guarda, después se cobra.** El intento se guarda con un cobro
  provisional (`por-confirmar-<intentoId>`) antes de llamar a Openpay.
- **La respuesta se aplica con el intento bloqueado.** cartera bloquea la fila
  del intento y aplica la respuesta de Openpay solo si nadie lo resolvió mientras
  tanto (por ejemplo, la confirmación o el reconciliador).
- **Un fallo después del cobro no pierde el dinero.** Si el proceso se cae o la
  base de datos falla después de que Openpay cobró, el intento sigue
  `PENDIENTE` y el [reconciliador](#el-reconciliador) lo termina: encuentra el
  cobro por `order_id`, que es el identificador del intento. Si no hubo cobro,
  el intento se cierra por vencimiento.
- **Una segunda petición simultánea no cobra dos veces.** Recibe «Estamos
  confirmando el pago con Openpay…» (o el estado final), nunca un segundo cobro.

### Política de seguridad de contenido (CSP)

Como el formulario de tarjeta está en una página de CrediYa, nginx
(`frontend/nginx/default.conf.template`) envía la cabecera
`Content-Security-Policy`. Evita que un script ajeno lea los campos o que se
envíen datos a un sitio no previsto:

- `script-src`: solo scripts de CrediYa y de Openpay.js de Colombia
  (`resources.openpay.co`), sin `unsafe-inline` ni `unsafe-eval`. Los scripts
  de `openpay.s3.amazonaws.com` son la versión de México: envían la tarjeta a
  la API de México y no a la de Colombia, y esta política los bloquearía.
- `connect-src`: `/api` y las API de Openpay (sandbox y producción), adonde
  Openpay.js envía la tarjeta.
- `img-src` y `frame-src` permiten `https`, por la huella de dispositivo de
  Openpay y porque Openpay devuelve al cliente desde su página de pago.
- `style-src` admite estilos en línea, porque Angular y los diálogos los
  escriben; no ejecutan código.
- Sin plugins, sin cambiar la base de las URL, formularios solo hacia CrediYa y
  sin que nadie incruste la aplicación.

Como `script-src` no admite scripts en línea, `angular.json` desactiva
`inlineCritical`: esa opción añadía al enlace del CSS un manejador `onload` en
línea, que la política bloquearía. Si Openpay cambia las direcciones de sus
scripts, hay que ajustar la política y las constantes de
`frontend/src/app/features/tarjetas/data-access/openpay.service.ts`.

### Tarjetas de prueba

Openpay publica tarjetas aprobadas y rechazadas para el *sandbox* en
<https://documents.openpay.co/pruebas>. Úselas con un vencimiento futuro y un
CVV de tres dígitos. Esta guía no copia números de tarjeta.

## Referencia de la API

Los tres endpoints de esta tabla son solo para el rol CLIENTE. Los de tarjetas
guardadas están en [Tarjetas guardadas](#tarjetas-guardadas).

| Método y ruta | Qué hace | Respuesta |
|---|---|---|
| `GET /api/creditos/pagos/pasarela` | Indica el modo activo y, si se pueden guardar tarjetas, los datos públicos para Openpay.js. | `200` con `{"pasarela": "simulada", "tarjetas": null}` u `{"pasarela": "openpay", "tarjetas": …}` |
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
| `RECHAZADO` | El cobro se revirtió, el intento venció o superó el plazo del pago en curso, o su página se cerró para pagar con una tarjeta guardada. | Nulo. | Razón del rechazo, del vencimiento o del cierre, si la hay. |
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
- **Pagar una página vencida.** No se puede: Openpay cierra la página de pago
  cuando vence. El 21 de diciembre de 2026, una página vencida mostró «El link
  de cobro ya fue procesado, esta en estado: EXPIRED». El cliente debe empezar un
  pago nuevo desde CrediYa. Una pestaña antigua que ya estaba en el último paso
  tampoco puede pagar. El 22 de diciembre de 2026, con la página vencida, el
  formulario de tarjeta respondió HTTP 412 (error 1022 «The transaction has been
  expired»), la confirmación en efectivo respondió HTTP 422, elegir PSE mostró
  «Este link del checkout … ya fue procesado» y no se creó ningún cobro. No se
  probó enviar un formulario de PSE que ya estaba abierto, ni reintentar en una
  pestaña donde una tarjeta ya había fallado.
- **El *sandbox* no cancela el efectivo vencido.** Un cobro en efectivo que nadie
  pagó sigue `in_progress` en Openpay después de su `due_date`. CrediYa lo cierra
  como `RECHAZADO` pasado `PAGOS_VIGENCIA_PAGO_EN_CURSO` (2 h por defecto).
- **Página de pago abandonada.** El reconciliador cierra un intento de página que
  nadie pagó justo al vencer su vigencia, con «El intento de pago venció sin
  completarse. Inicie un nuevo pago.»
- **Cierre de la página a medias.** Si Openpay cierra la página y la llamada
  siguiente falla, el intento queda `PENDIENTE` con una página ya cerrada. Pagar
  de nuevo con la tarjeta guardada lo resuelve solo. En cambio, «Otro medio de
  pago» lleva a la página cerrada hasta que el intento venza.
- **Pago confirmado tarde.** Un pago que Openpay confirma después de
  `PAGOS_VIGENCIA_PAGO_EN_CURSO` no se aplica automáticamente: el intento ya se
  cerró y hace falta una revisión manual en el panel de Openpay.
- **Medios de pago.** Openpay no ofrece Nequi ni Daviplata. Bre-B requiere que el
  soporte de Openpay habilite los cobros con QR. CrediYa no puede cambiar el
  aspecto de la página de Openpay.
- **3D Secure abandonado.** Si el cliente deja a medias la página de 3D Secure de
  su banco, la cuota queda ocupada hasta 2 horas (`PAGOS_VIGENCIA_PAGO_EN_CURSO`)
  mientras Openpay reporta el cobro pendiente.
- **Cliente borrado en Openpay.** Si alguien borra al cliente de Openpay fuera de
  CrediYa, el vínculo guardado queda obsoleto: guardar una tarjeta responde
  «No se pudo leer la tarjeta…» (`TARJETA_TOKEN_INVALIDO`) y listar responde 503.
  CrediYa no limpia ese vínculo solo.
- **El límite de 10 tarjetas no es atómico.** Dos guardados simultáneos podrían
  dejar 11.
- **`PAGO_EN_CURSO` (409) es raro, pero posible.** Con tarjeta guardada una
  segunda petición simultánea recibe «Estamos confirmando…». El 409 solo queda
  para dos inserciones en el mismo instante o un intento de página sin cobro.
- **Falta probar con el *sandbox* real:** borrar una tarjeta guardada, un cobro
  rechazado y 3D Secure con una tarjeta guardada. Ya se comprobó que guardar una
  tarjeta (21 de diciembre de 2026) y pagar una cuota con ella (22 de diciembre
  de 2026) funcionan, sin bloqueos de la política de seguridad.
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
- **«No se encontró la tarjeta» al pagar.** La tarjeta ya no está en Openpay: se
  borró en otra ventana o en el panel de Openpay. Recargue la página y elija otra.
- **«Guardar tarjetas no está disponible en este ambiente.»** Falta
  `OPENPAY_PUBLIC_KEY`, o cartera no se recreó después de editar `.env`
  (ver [Tarjetas guardadas](#tarjetas-guardadas)).
- **La sesión se perdió al volver de Openpay.** El servidor web envía a
  `localhost` las visitas que llegan por `127.0.0.1`. Si la página aún pide
  ingresar, el cliente inició sesión desde otra dirección, o en otra ventana u
  otro navegador. Ingrese desde `http://localhost:8080` y repita el pago.
