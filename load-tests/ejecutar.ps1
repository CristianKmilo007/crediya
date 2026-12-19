# =====================================================================
# Ejecuta la prueba de carga de CrediYa (load-tests/simulaciones.jmx) con
# JMeter en modo CLI (sin interfaz gráfica, que es la forma correcta de
# generar carga) y deja el informe HTML en una carpeta con la fecha y la hora.
#
# Uso (la bandera -ExecutionPolicy vale solo para este proceso):
#   powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 -Usuarios 20 -Duracion 300
#   powershell -NoProfile -ExecutionPolicy Bypass -File load-tests/ejecutar.ps1 -SoloMostrar
#
# Qué hace:
#   1. Convierte -BaseUrl en las propiedades protocolo, host y puerto del plan.
#   2. Busca JMeter: primero $env:JMETER_HOME\bin\jmeter.bat, y si no existe,
#      el comando "jmeter" del PATH.
#   3. Ejecuta: jmeter -n -t simulaciones.jmx -l resultados.jtl -e -o reporte -J...
#      dentro de load-tests/resultados/<yyyyMMdd-HHmmss>/ (carpeta ignorada por Git).
#   4. Imprime la ruta del informe (reporte\index.html) y termina con el mismo
#      código de salida que JMeter.
#
# Con -SoloMostrar solo se imprime el comando: no se busca ni se ejecuta JMeter
# y no se crea ninguna carpeta.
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
    [switch]$SoloMostrar
)

$ErrorActionPreference = 'Stop'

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
exit $codigo
