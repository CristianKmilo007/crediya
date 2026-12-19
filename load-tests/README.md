# Prueba de carga con JMeter

Esta carpeta contiene una prueba de carga de **Apache JMeter** sobre la
simulación pública de crédito, `GET /api/simulaciones?monto=&plazo=`.

| Archivo | Para qué sirve |
|---|---|
| `simulaciones.jmx` | El plan de JMeter. Cada elemento lleva su explicación en el campo *Comentarios*. |
| `datos/simulaciones.csv` | 30 pares `monto,plazo` dentro de los rangos del negocio (1.000.000 a 50.000.000 COP y 6 a 60 meses). Sin fila de encabezado: los nombres de las columnas se definen en el plan. |
| `ejecutar.ps1` | Ejecuta el plan en modo CLI y genera el informe HTML. |
| `resultados/` | Salida de cada ejecución (ignorada por Git). |

## Qué mide

Cuántas simulaciones por segundo soporta el sistema y cómo responde bajo carga:
**rendimiento** (throughput), **tiempos de respuesta** (media y percentiles 90, 95
y 99), **errores** y cuántas peticiones rechaza el **límite de peticiones** (HTTP
429). Cada usuario virtual pide simulaciones con datos variados, con una pausa
aleatoria entre una y otra. La ruta recorrida es la real: JMeter → nginx
(contenedor `web`) → solicitudes → Redis (límite por IP) y PostgreSQL (tasa vigente).

La validación de cada respuesta (un solo *JSR223 Assertion* en Groovy):

- **200**: el cuerpo debe traer `monto`, `plazoMeses`, `tasaEfectivaAnual`,
  `tasaMensual`, `cuotaMensual` y `totalAPagar` como números, con cuota mayor que cero.
- **429**: se considera correcta, pero se renombra a `GET /api/simulaciones (429 límite)`
  para que el informe la muestre en una **fila aparte** y no como error.
- **Cualquier otro código**: falla con un mensaje claro.

## 1. Instalar JMeter (lo hace usted)

La versión vigente al escribir esto es **Apache JMeter 5.6.3**, que requiere
**Java 8 o superior**; con su Java 21 funciona. Revise siempre
<https://jmeter.apache.org/download_jmeter.cgi> por si hay una versión nueva.

1. Descargue el binario `apache-jmeter-5.6.3.zip` de esa página.
2. Verifique su integridad: en la misma página está el enlace *sha512* del
   archivo. En PowerShell, compare ambos valores:

   ```powershell
   Get-FileHash .\apache-jmeter-5.6.3.zip -Algorithm SHA512
   ```

   El resultado debe ser idéntico al contenido del archivo `.sha512`. Si no
   coincide, descargue de nuevo y no lo use.
3. Descomprima el zip en una carpeta suya, por ejemplo `C:\Herramientas\apache-jmeter-5.6.3`.
4. Indíquele a la prueba dónde está, con **una** de estas dos opciones:
   - Variable de entorno `JMETER_HOME` con esa carpeta (la que contiene `bin\jmeter.bat`):

     ```powershell
     [Environment]::SetEnvironmentVariable('JMETER_HOME', 'C:\Herramientas\apache-jmeter-5.6.3', 'User')
     ```

     (abra una terminal nueva para que se aplique), o
   - agregue `C:\Herramientas\apache-jmeter-5.6.3\bin` al `PATH`.

## 2. Levantar la pila con un límite alto

solicitudes limita la simulación a **30 peticiones por minuto y por IP**
(`SIMULACION_LIMITE_POR_MINUTO`). En Docker Desktop todo el tráfico llega a nginx
desde la IP de la puerta de enlace de Docker, así que **todos los clientes (JMeter
incluido) comparten un solo cupo**: con la configuración normal casi todas las
peticiones de una prueba de carga responderían 429 y no se mediría el servicio.

Suba el límite **antes** de levantar los contenedores:

```powershell
$env:SIMULACION_LIMITE_POR_MINUTO = 100000
docker compose --profile app up -d --wait
```

También puede agregar la línea `SIMULACION_LIMITE_POR_MINUTO=100000` a su `.env`.
Si la pila ya estaba arriba con el límite normal, ejecute de nuevo el mismo
`docker compose --profile app up -d --wait`: Compose recrea solo solicitudes.
(El valor `0` también desactiva el límite.)

## 3. Ejecutar

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1
```

Parámetros (todos opcionales):

| Parámetro | Por defecto | Significado |
|---|---|---|
| `-BaseUrl` | `http://localhost:8080` | Dirección del sistema; se descompone en protocolo, host y puerto |
| `-Usuarios` | 10 | Usuarios virtuales simultáneos |
| `-Rampa` | 30 | Segundos en que se incorporan todos los usuarios |
| `-Duracion` | 120 | Duración total, en segundos |
| `-PausaMs` | 200 | Pausa aleatoria máxima entre peticiones de un usuario, en ms (0 = sin pausa) |
| `-SoloMostrar` | | Imprime el comando de JMeter sin ejecutarlo (busca JMeter solo para avisar si falta) |
| `-ResumirJtl <ruta>` | | Solo resume un archivo JTL que ya existe, sin buscar ni ejecutar JMeter |

Ejemplo, con carga mayor: `... ejecutar.ps1 -Usuarios 50 -Rampa 60 -Duracion 300`.
Al terminar, el script imprime la ruta del informe, el resumen de las muestras y
el código de salida (vea más abajo). Los archivos quedan en
`load-tests/resultados/<aaaaMMdd-HHmmss>/`:

- `resultados.jtl`: una fila por petición (datos crudos).
- `reporte/index.html`: el informe HTML. Ábralo con el navegador.

### Resumen y código de salida

JMeter en modo CLI **termina con código 0 aunque las muestras fallen sus
aserciones**. Por eso, al terminar, `ejecutar.ps1` lee `resultados.jtl` (el CSV por
defecto, con encabezado; usa las columnas `success` y `label`) y muestra:

| Línea | Qué cuenta |
|---|---|
| Muestras totales | Todas las filas del JTL |
| Correctas (OK) | Respuestas 200 validadas |
| Límite (429) | Filas cuya etiqueta contiene `(429 límite)`: las rechazadas por el límite por IP. Son esperadas y **no son fallos** |
| Fallidas | Muestras con `success` distinto de `true` que no son 429 |
| Tasa de error | Fallidas dividido por las totales, en porcentaje |

Código de salida del script:

| Código | Significado |
|---|---|
| 1 | Hubo al menos una muestra fallida distinta del 429 |
| el de JMeter | No hubo fallos: se devuelve el código propio de JMeter (normalmente 0) |
| 2 | `-BaseUrl` no es una dirección http o https válida |
| 3 | No se encontró JMeter |
| 4 | Con `-ResumirJtl`, el archivo indicado no existe |
| 5 | Con `-ResumirJtl`, el JTL está vacío o no trae las columnas `success` y `label`: no se pudo resumir |

Si el JTL está vacío o no trae las columnas `success` y `label` (por ejemplo, si se
configuró otro formato de salida), el script avisa y omite el resumen. En una
ejecución completa el código de salida es entonces el de JMeter; con `-ResumirJtl`
es 5, porque no hay nada que confirmar.

Para revisar una corrida anterior sin volver a ejecutarla (no necesita JMeter):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 `
  -ResumirJtl load-tests/resultados/<aaaaMMdd-HHmmss>/resultados.jtl
```

## 4. Leer el informe

Abra `reporte/index.html`.

- **Dashboard > APDEX y Statistics**: una fila por etiqueta. Mire el número de
  muestras (`#Samples`), el porcentaje de error (`Error %`), el tiempo medio, los
  percentiles 90, 95 y 99, y el rendimiento (`Throughput`, peticiones por segundo).
- **Fila `GET /api/simulaciones`**: las respuestas 200 validadas. Su `Error %`
  debe ser 0: si no, vea en *Errors* el mensaje del *assertion*.
- **Fila `GET /api/simulaciones (429 límite)`**: las respuestas rechazadas por el
  límite. Con el límite alto debe estar ausente o casi.
- **Charts > Over Time**: *Response Times Over Time* muestra si la latencia sube
  al llegar todos los usuarios; *Throughput* muestra la capacidad sostenida.
- **Errors**: tabla de errores por tipo, con el mensaje que escribió la validación.

Un percentil 95 que crece mucho cuando se completa la rampa indica saturación
(en la pila de Compose, solicitudes está limitada a 1 GiB de memoria).

## 5. Ver el límite de peticiones a propósito

Para ver la fila de 429, haga la prueba **sin** subir el límite (30 por minuto y
por IP). Si ya subió el valor, restáurelo primero (paso 7) y recree los contenedores:

```powershell
Remove-Item Env:SIMULACION_LIMITE_POR_MINUTO -ErrorAction SilentlyContinue
docker compose --profile app up -d --wait
powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 -Usuarios 5 -Rampa 5 -Duracion 60
```

En el informe, casi todas las muestras estarán en `GET /api/simulaciones (429 límite)`
y solo unas 30 por minuto en la fila de 200. Eso demuestra el límite por IP, con
Redis como contador, funcionando bajo carga. (Si tiene definida la variable en
`.env`, quite o cambie esa línea.)

## 6. Probar otros entornos

- **Kubernetes local (Docker Desktop):** el servicio `web` escucha en el NodePort
  30080: `ejecutar.ps1 -BaseUrl http://localhost:30080`. El límite sale del
  ConfigMap; vea `infra/k8s/README.md` para cambiarlo.
- **EC2:** `ejecutar.ps1 -BaseUrl http://<IP-publica>`. **Cuidado con los
  créditos y con el límite:** el overlay `ec2` fija el límite en **120 por
  minuto y por IP**, y la prueba parte desde una sola IP; con más de 2
  peticiones por segundo verá filas de 429. Una carga alta también consume la
  transferencia de la instancia. Use pocos usuarios y pocos minutos, y apague la
  instancia al terminar.

## 7. Restaurar el límite normal

Al terminar una prueba de carga local, vuelva al límite de 30:

```powershell
Remove-Item Env:SIMULACION_LIMITE_POR_MINUTO -ErrorAction SilentlyContinue
docker compose --profile app up -d --wait
```

(Y quite la línea de `.env` si la agregó.) Si no lo hace, la simulación quedaría
sin protección en su entorno local.

## Buenas prácticas de JMeter

- **Interfaz gráfica solo para editar el plan; la carga, en modo CLI.** La
  interfaz consume mucha memoria y CPU y falsea los tiempos. Para editar:
  `%JMETER_HOME%\bin\jmeter.bat` y abra `simulaciones.jmx`.
- Ejecute JMeter en una máquina con capacidad: aquí comparte CPU con Docker, así
  que los números son orientativos, no de capacidad real.
- No active listeners pesados (como *Ver árbol de resultados*) durante la carga.
  El plan trae uno **deshabilitado** solo para depurar con pocos usuarios.
