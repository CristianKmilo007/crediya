# =====================================================================
# Ejecuta la prueba de carga de CrediYa (load-tests/simulaciones.jmx) con
# JMeter en modo CLI (sin interfaz gráfica, que es la forma correcta de
# generar carga) y deja el informe HTML en una carpeta con la fecha y la hora.
#
# Uso (la bandera -ExecutionPolicy vale solo para este proceso):
#   powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 -Usuarios 20 -Duracion 300
#   powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 -SoloMostrar
#   powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 -ResumirJtl load-tests/resultados/<fecha>/resultados.jtl
#
# Qué hace:
#   1. Convierte -BaseUrl en las propiedades protocolo, host y puerto del plan.
#   2. Busca JMeter: primero $env:JMETER_HOME\bin\jmeter.bat, y si no existe,
#      el comando "jmeter" del PATH.
#   3. Ejecuta: jmeter -n -t simulaciones.jmx -l resultados.jtl -e -o reporte -J...
#      dentro de load-tests/resultados/<yyyyMMdd-HHmmss>/ (carpeta ignorada por Git).
#   4. Imprime la ruta del informe (reporte\index.html) y resume el archivo
#      resultados.jtl: muestras totales, correctas, rechazadas por el límite
#      (429), fallidas y tasa de error.
#   5. Termina con código 1 si alguna muestra falló por una causa distinta del
#      límite (429); si no, con el mismo código de salida que JMeter.
#
# Por qué el resumen: JMeter en modo CLI termina con código 0 aunque las muestras
# fallen sus aserciones. Sin este resumen, una prueba con errores parecería exitosa
# para un script o para el CI.
#
# Con -SoloMostrar solo se imprime el comando: no se ejecuta JMeter y no se crea
# ninguna carpeta. Sí se busca JMeter, únicamente para avisar si no está instalado.
#
# Con -ResumirJtl <ruta> solo se resume un archivo JTL que ya existe: no se busca
# ni se ejecuta JMeter. Sirve para revisar una corrida anterior (y para probar el
# resumen sin tener JMeter). Código de salida: 0 sin fallos, 1 con fallos,
# 4 si el archivo no existe, 5 si el JTL no se pudo resumir (vacío o sin las
# columnas success y label).
#
# Compatible con Windows PowerShell 5.1 y PowerShell 7. El archivo se guarda en
# UTF-8 con BOM porque 5.1 lee los archivos sin BOM como ANSI y rompería las tildes.
# =====================================================================
param(
    # Dirección base del sistema. Se descompone con [Uri] en protocolo, host y puerto.
    [string]$BaseUrl = 'http://localhost:8080',
    # Usuarios virtuales simultáneos.
    [ValidateRange(1, 100000)][int]$Usuarios = 10,
    # Segundos que tardan en incorporarse todos los usuarios (rampa de subida).
    [ValidateRange(0, 86400)][int]$Rampa = 30,
    # Duración total de la prueba, en segundos (incluye la rampa).
    [ValidateRange(1, 86400)][int]$Duracion = 120,
    # Pausa aleatoria máxima entre peticiones de un usuario, en milisegundos (0 = sin pausa).
    [ValidateRange(0, 600000)][int]$PausaMs = 200,
    # Solo imprime el comando de JMeter, sin ejecutarlo.
    [switch]$SoloMostrar,
    # Solo resume un archivo JTL existente (sin JMeter).
    [string]$ResumirJtl
)

$ErrorActionPreference = 'Stop'

# ---------------------------------------------------------------------
# Resumen del archivo JTL
#   El JTL por defecto de JMeter es un CSV con encabezado. Se usan sus columnas
#   "label" y "success". El plan relabela las respuestas 429 como
#   "... (429 límite)" y las deja como correctas, para que el informe HTML las
#   muestre aparte; aquí se cuentan aparte y NO son fallos.
#   Devuelve la cantidad de muestras fallidas (sin contar los 429), o $null si
#   no se pudo resumir (archivo vacío o sin esas columnas).
# ---------------------------------------------------------------------
function Resumir-Jtl([string]$ruta) {
    $filas = @(Import-Csv -LiteralPath $ruta -Encoding UTF8)
    if ($filas.Count -eq 0) {
        Write-Host "Aviso: el archivo $ruta no tiene muestras; no se puede resumir."
        return $null
    }
    $columnas = @($filas[0].PSObject.Properties.Name)
    if (($columnas -notcontains 'success') -or ($columnas -notcontains 'label')) {
        Write-Host "Aviso: el archivo $ruta no tiene las columnas 'success' y 'label' (¿no es el CSV por defecto de JMeter?); se omite el resumen."
        return $null
    }

    $total = $filas.Count
    $limite = 0
    $fallos = 0
    foreach ($fila in $filas) {
        if ($fila.label -like '*(429 límite)*') { $limite++ }
        elseif ($fila.success -ne 'true') { $fallos++ }
    }
    $correctas = $total - $limite - $fallos
    $tasa = ($fallos / $total * 100).ToString('0.00', [Globalization.CultureInfo]::InvariantCulture)

    Write-Host ''
    Write-Host "Resumen de $ruta"
    Write-Host "  Muestras totales : $total"
    Write-Host "  Correctas (OK)   : $correctas"
    Write-Host "  Límite (429)     : $limite   (esperadas: el límite por IP del sistema; no cuentan como fallo)"
    Write-Host "  Fallidas         : $fallos"
    Write-Host "  Tasa de error    : $tasa %   (fallidas / totales)"
    if ($fallos -gt 0) {
        Write-Host 'RESULTADO: hay muestras fallidas distintas del 429. Código de salida 1.'
    }
    return $fallos
}

# ---------------------------------------------------------------------
# Modo -ResumirJtl: solo resume y termina (no toca JMeter ni la red).
# ---------------------------------------------------------------------
if ($ResumirJtl) {
    if (-not (Test-Path -LiteralPath $ResumirJtl -PathType Leaf)) {
        Write-Host "ERROR: no existe el archivo JTL '$ResumirJtl'."
        exit 4
    }
    $fallosResumen = Resumir-Jtl $ResumirJtl
    if ($null -eq $fallosResumen) { exit 5 }   # no se pudo resumir: no se declara éxito
    if ($fallosResumen -gt 0) { exit 1 }
    exit 0
}

# ---------------------------------------------------------------------
# 1. Descomponer la dirección base
# ---------------------------------------------------------------------
$uri = $null
if (-not [Uri]::TryCreate($BaseUrl, [UriKind]::Absolute, [ref]$uri) -or
    ($uri.Scheme -ne 'http' -and $uri.Scheme -ne 'https')) {
    Write-Host "ERROR: BaseUrl no es una dirección http o https válida: '$BaseUrl'. Ejemplo: http://localhost:8080"
    exit 2
}
# [Uri] ya trae el puerto por defecto (80 para http, 443 para https) si no se escribió uno.
$protocolo = $uri.Scheme
$servidor = $uri.Host
$puerto = $uri.Port

# ---------------------------------------------------------------------
# 2. Rutas de entrada y de salida
# ---------------------------------------------------------------------
# $PSScriptRoot es la carpeta de este script (load-tests), sin importar desde dónde se ejecute.
$plan = Join-Path $PSScriptRoot 'simulaciones.jmx'
$marca = Get-Date -Format 'yyyyMMdd-HHmmss'
$carpeta = Join-Path (Join-Path $PSScriptRoot 'resultados') $marca
$archivoJtl = Join-Path $carpeta 'resultados.jtl'
# JMeter exige que la carpeta del informe no exista o esté vacía: se deja que la cree él.
$carpetaReporte = Join-Path $carpeta 'reporte'

# ---------------------------------------------------------------------
# 3. Argumentos de JMeter
#    -n sin interfaz, -t plan, -l resultados crudos, -e genera el informe
#    al terminar, -o carpeta del informe, -J define una propiedad del plan.
# ---------------------------------------------------------------------
$argumentos = @(
    '-n',
    '-t', $plan,
    '-l', $archivoJtl,
    '-e',
    '-o', $carpetaReporte,
    "-Jprotocolo=$protocolo",
    "-Jhost=$servidor",
    "-Jpuerto=$puerto",
    "-Jusuarios=$Usuarios",
    "-Jrampa=$Rampa",
    "-Jduracion=$Duracion",
    "-Jpausa_ms=$PausaMs"
)

# Escribe un argumento entre comillas si tiene espacios (solo para mostrarlo).
function Mostrar([string]$texto) {
    if ($texto -match '\s') { return '"' + $texto + '"' }
    return $texto
}

# ---------------------------------------------------------------------
# 4. Localizar JMeter
# ---------------------------------------------------------------------
$jmeter = $null
if ($env:JMETER_HOME) {
    # En Windows el lanzador es jmeter.bat; en Linux o macOS (PowerShell 7) es "jmeter".
    foreach ($nombre in @('jmeter.bat', 'jmeter')) {
        $candidato = Join-Path (Join-Path $env:JMETER_HOME 'bin') $nombre
        if (Test-Path -LiteralPath $candidato -PathType Leaf) { $jmeter = $candidato; break }
    }
}
if (-not $jmeter) {
    $enRuta = Get-Command 'jmeter' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($enRuta) { $jmeter = $enRuta.Source }
}

if ($SoloMostrar) {
    # No se exige JMeter instalado: se muestra el lanzador previsto.
    $lanzador = $jmeter
    if (-not $lanzador) { $lanzador = 'jmeter' }
    Write-Host 'Comando que se ejecutaría (no se ejecuta con -SoloMostrar):'
    Write-Host ((@($lanzador) + $argumentos | ForEach-Object { Mostrar $_ }) -join ' ')
    if (-not $jmeter) {
        Write-Host 'Aviso: no se encontró JMeter (ni JMETER_HOME ni "jmeter" en el PATH). Vea load-tests/README.md.'
    }
    exit 0
}

if (-not $jmeter) {
    Write-Host ('ERROR: No se encontró JMeter. Defina la variable de entorno JMETER_HOME con la carpeta de JMeter ' +
        '(la que contiene bin\jmeter.bat) o agregue su carpeta bin al PATH. Vea load-tests/README.md.')
    exit 3
}

# ---------------------------------------------------------------------
# 5. Ejecutar
# ---------------------------------------------------------------------
New-Item -ItemType Directory -Path $carpeta -Force | Out-Null
Write-Host ("Destino: $BaseUrl  |  usuarios: $Usuarios  |  rampa: $Rampa s  |  duración: $Duracion s  |  pausa máx.: $PausaMs ms")
Write-Host ((@($jmeter) + $argumentos | ForEach-Object { Mostrar $_ }) -join ' ')

& $jmeter @argumentos
$codigo = $LASTEXITCODE

# ---------------------------------------------------------------------
# 6. Resultado
# ---------------------------------------------------------------------
$indice = Join-Path $carpetaReporte 'index.html'
if (Test-Path -LiteralPath $indice) {
    Write-Host ''
    Write-Host "Informe HTML: $indice"
}
else {
    Write-Host ''
    Write-Host "No se generó el informe. Revise $carpeta (jmeter.log y resultados.jtl)."
}

# JMeter sale con 0 aunque fallen las aserciones: se revisa el JTL.
$fallos = $null
if (Test-Path -LiteralPath $archivoJtl -PathType Leaf) {
    $fallos = Resumir-Jtl $archivoJtl
}
else {
    Write-Host "Aviso: no se encontró $archivoJtl; no se puede resumir."
}
if ($null -ne $fallos -and $fallos -gt 0) { exit 1 }
exit $codigo
