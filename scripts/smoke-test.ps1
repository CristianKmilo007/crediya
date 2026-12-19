# =====================================================================
# Prueba de humo de CrediYa: recorre el flujo completo a través del
# contenedor web (nginx), igual que lo haría el navegador.
#
# Uso (la bandera -ExecutionPolicy vale solo para este proceso):
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/smoke-test.ps1
#
# Pasos (cada uno imprime una línea OK o FAIL; el script termina con
# código 1 en el primer fallo):
#   1. Espera a que el sistema responda: simulaciones 200 (solicitudes) y
#      creditos y notificaciones 401 sin token. Un 401 prueba que nginx enruta
#      la ruta y que el servicio ya está arriba (el token se valida antes).
#   2. Ingreso de un cliente y del analista.
#   3. Simulación.
#   4. Solicitud que cumple la regla del 30 %.
#   5. Aprobación por el analista.
#   6. Aparece el crédito en cartera con los mismos datos (prueba que los
#      campos del evento viajan bien de punta a punta).
#   7. Pago de la cuota 1 con una Idempotency-Key nueva: 200.
#   8. La misma llave otra vez: 409 PAGO_DUPLICADO.
#   9. Segunda solicitud y su rechazo con motivo.
#  10. Llegan las notificaciones esperadas de esta ejecución.
#
# Compatible con Windows PowerShell 5.1 y PowerShell 7: sin operador ternario
# ni "??", con -UseBasicParsing, el código de estado se lee de la excepción
# y el cuerpo de un error sale de ErrorDetails (7) o del flujo de la respuesta (5.1).
# El archivo se guarda en UTF-8 con BOM porque 5.1 lee los archivos sin
# BOM como ANSI y rompería las tildes.
# =====================================================================
param(
    # Dirección del contenedor web (nginx reenvía /api a los servicios).
    [string]$BaseUrl = 'http://localhost:8080',
    # Tiempo máximo de espera, en segundos, para cada espera (arranque, crédito, notificaciones).
    [int]$TimeoutSeconds = 180,
    # Usuarios de demostración (ver el README de cada servicio).
    [string]$Cliente = 'cliente1',
    [string]$ClaveCliente = 'cliente123',
    [string]$Analista = 'analista1',
    [string]$ClaveAnalista = 'analista123'
)

$ErrorActionPreference = 'Stop'
$BaseUrl = $BaseUrl.TrimEnd('/')
$script:paso = 0

# ---------------------------------------------------------------------
# Utilidades
# ---------------------------------------------------------------------

# Registra un paso correcto.
function Ok([string]$texto) {
    $script:paso++
    Write-Host ('[{0,2}] OK   {1}' -f $script:paso, $texto)
}

# Registra el fallo y termina el script con código 1.
function Fallar([string]$texto) {
    $script:paso++
    Write-Host ('[{0,2}] FAIL {1}' -f $script:paso, $texto)
    exit 1
}

# Llama a la API y devuelve un objeto con Status (int) y Json (objeto o $null).
# Nunca lanza por un código HTTP de error: en 5.1 la excepción trae la respuesta.
function Invocar([string]$metodo, [string]$ruta, $cuerpo = $null, [string]$token = $null, [hashtable]$cabeceras = @{}) {
    $h = @{ 'Accept' = 'application/json' }
    foreach ($k in $cabeceras.Keys) { $h[$k] = $cabeceras[$k] }
    if ($token) { $h['Authorization'] = 'Bearer ' + $token }
    $args2 = @{ Uri = $BaseUrl + $ruta; Method = $metodo; Headers = $h; UseBasicParsing = $true; TimeoutSec = 30 }
    if ($null -ne $cuerpo) {
        $args2['Body'] = [System.Text.Encoding]::UTF8.GetBytes(($cuerpo | ConvertTo-Json -Compress))
        $args2['ContentType'] = 'application/json; charset=utf-8'
    }
    $estado = 0
    $texto = ''
    try {
        $r = Invoke-WebRequest @args2
        $estado = [int]$r.StatusCode
        $texto = $r.Content
    }
    catch {
        $falla = $_
        $resp = $falla.Exception.Response
        if ($null -ne $resp) {
            # En 5.1 y en 7 el estado es un valor enumerado: se convierte a número.
            $estado = [int]$resp.StatusCode
            if ($null -ne $falla.ErrorDetails -and $falla.ErrorDetails.Message) {
                # PowerShell 7 (y a veces 5.1) deja el cuerpo del error aquí.
                $texto = $falla.ErrorDetails.Message
            }
            elseif ($resp -is [System.Net.HttpWebResponse]) {
                # Windows PowerShell 5.1: el cuerpo se lee del flujo de la respuesta.
                try {
                    $lector = New-Object System.IO.StreamReader($resp.GetResponseStream(), [System.Text.Encoding]::UTF8)
                    $texto = $lector.ReadToEnd()
                    $lector.Close()
                }
                catch { $texto = '' }
            }
        }
    }
    $json = $null
    if ($texto) {
        try { $json = $texto | ConvertFrom-Json } catch { $json = $null }
    }
    return New-Object psobject -Property @{ Status = $estado; Json = $json; Texto = $texto }
}

# Ingresa y devuelve la respuesta del login ya validada.
function Ingresar([string]$usuario, [string]$clave) {
    $r = Invocar 'POST' '/api/auth/login' @{ usuario = $usuario; clave = $clave }
    if ($r.Status -ne 200 -or -not $r.Json.token) {
        Fallar ("ingreso de ${usuario}: se esperaba 200 con token y llegó " + $r.Status + ' ' + $r.Texto)
    }
    return $r.Json
}

# Comparación numérica (los JSON traen números con 2 decimales).
function Igual($a, $b) { return [math]::Abs([decimal]$a - [decimal]$b) -lt [decimal]0.005 }

# Repite una consulta cada 2 s hasta que el bloque devuelva algo distinto de $null.
function Esperar([scriptblock]$consulta) {
    $limite = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $limite) {
        $v = & $consulta
        if ($null -ne $v) { return $v }
        Start-Sleep -Seconds 2
    }
    return $null
}

# Marca única de esta ejecución: separa lo creado ahora de ejecuciones anteriores.
$marca = Get-Date -Format 'yyyyMMddHHmmss'

# ---------------------------------------------------------------------
# 1. Esperar a que el sistema responda
# ---------------------------------------------------------------------
$simulacionRuta = '/api/simulaciones?monto=5000000&plazo=12'
# Cada servicio se espera por separado: ruta y estado que prueban que está arriba.
$comprobaciones = @(
    @{ Ruta = $simulacionRuta; Esperado = 200 },
    @{ Ruta = '/api/creditos'; Esperado = 401 },
    @{ Ruta = '/api/notificaciones'; Esperado = 401 }
)
foreach ($c in $comprobaciones) {
    $ruta = $c.Ruta
    $esperado = $c.Esperado
    $listo = Esperar {
        $r = Invocar 'GET' $ruta
        if ($r.Status -eq $esperado) { return $r }
        return $null
    }
    if ($null -eq $listo) { Fallar "GET $ruta no respondió $esperado en $TimeoutSeconds s ($BaseUrl)" }
}
Ok 'el sistema responde: simulaciones 200, creditos 401 y notificaciones 401 (sin token)'

# ---------------------------------------------------------------------
# 2. Ingreso
# ---------------------------------------------------------------------
$loginCliente = Ingresar $Cliente $ClaveCliente
$loginAnalista = Ingresar $Analista $ClaveAnalista
if ($loginCliente.rol -ne 'CLIENTE' -or $loginAnalista.rol -ne 'ANALISTA') {
    Fallar ('roles inesperados: ' + $loginCliente.rol + ' / ' + $loginAnalista.rol)
}
$tokenCliente = $loginCliente.token
$tokenAnalista = $loginAnalista.token
# Ids de las notificaciones que ya existen: la prueba espera solo las nuevas (paso 10).
$previas = Invocar 'GET' '/api/notificaciones' $null $tokenCliente
if ($previas.Status -ne 200) { Fallar ('listar notificaciones: ' + $previas.Status + ' ' + $previas.Texto) }
$notifPrevias = @(@($previas.Json) | ForEach-Object { $_.id })
Ok("ingreso de $Cliente (CLIENTE, " + $loginCliente.clienteId + ") y de $Analista (ANALISTA)")

# ---------------------------------------------------------------------
# 3. Simulación
# ---------------------------------------------------------------------
$sim = Invocar 'GET' $simulacionRuta
if ($sim.Status -ne 200 -or -not (Igual $sim.Json.monto 5000000) -or $sim.Json.plazoMeses -ne 12 -or [decimal]$sim.Json.cuotaMensual -le 0) {
    Fallar ('simulación inesperada: ' + $sim.Status + ' ' + $sim.Texto)
}
Ok ('simulación: cuota mensual ' + $sim.Json.cuotaMensual + ' a ' + $sim.Json.tasaEfectivaAnual + ' % E.A.')

# ---------------------------------------------------------------------
# 4. Solicitud que cumple la regla del 30 %
#    Con ingresos de 10.000.000 el tope es 3.000.000 y la cuota es ~450.000.
# ---------------------------------------------------------------------
$s1 = Invocar 'POST' '/api/solicitudes' @{ monto = 5000000; plazoMeses = 12; ingresosMensuales = 10000000 } $tokenCliente
if ($s1.Status -ne 201 -or $s1.Json.estado -ne 'PENDIENTE') {
    Fallar ('crear solicitud: se esperaba 201 PENDIENTE y llegó ' + $s1.Status + ' ' + $s1.Texto)
}
$solicitud = $s1.Json
Ok ('solicitud ' + $solicitud.id + ' creada en estado PENDIENTE')

# ---------------------------------------------------------------------
# 5. Aprobación
# ---------------------------------------------------------------------
$ap = Invocar 'POST' ('/api/solicitudes/' + $solicitud.id + '/aprobacion') $null $tokenAnalista
if ($ap.Status -ne 200 -or $ap.Json.estado -ne 'APROBADA') {
    Fallar ('aprobar: se esperaba 200 APROBADA y llegó ' + $ap.Status + ' ' + $ap.Texto)
}
Ok 'solicitud aprobada por el analista'

# ---------------------------------------------------------------------
# 6. El crédito aparece en cartera (llega por el evento solicitud.aprobada)
# ---------------------------------------------------------------------
$credito = Esperar {
    $r = Invocar 'GET' '/api/creditos' $null $tokenCliente
    if ($r.Status -eq 200 -and $null -ne $r.Json) {
        foreach ($c in @($r.Json)) { if ($c.solicitudId -eq $solicitud.id) { return $c } }
    }
    return $null
}
if ($null -eq $credito) { Fallar "no apareció un crédito para la solicitud $($solicitud.id) en $TimeoutSeconds s" }
# La lista no trae la tasa: se pide el detalle.
$det = Invocar 'GET' ('/api/creditos/' + $credito.id) $null $tokenCliente
if ($det.Status -ne 200) { Fallar ('detalle del crédito: ' + $det.Status + ' ' + $det.Texto) }
$d = $det.Json
$errores = @()
if (-not (Igual $d.monto $solicitud.monto)) { $errores += "monto $($d.monto) != $($solicitud.monto)" }
if ($d.plazoMeses -ne $solicitud.plazoMeses) { $errores += "plazoMeses $($d.plazoMeses) != $($solicitud.plazoMeses)" }
if (-not (Igual $d.tasaEfectivaAnual $solicitud.tasaEfectivaAnual)) { $errores += "tasaEfectivaAnual $($d.tasaEfectivaAnual) != $($solicitud.tasaEfectivaAnual)" }
if (-not (Igual $d.cuotaMensual $solicitud.cuotaMensual)) { $errores += "cuotaMensual $($d.cuotaMensual) != $($solicitud.cuotaMensual)" }
if ($errores.Count -gt 0) { Fallar ('el crédito no coincide con la solicitud: ' + ($errores -join '; ')) }
Ok ('crédito ' + $d.id + ' creado con monto, plazo, tasa y cuota iguales a los de la solicitud')

# ---------------------------------------------------------------------
# 7. Pago de la cuota 1 con una llave nueva
# ---------------------------------------------------------------------
$llave = [guid]::NewGuid().ToString()
$rutaPago = '/api/creditos/' + $d.id + '/cuotas/1/pago'
$p1 = Invocar 'POST' $rutaPago $null $tokenCliente @{ 'Idempotency-Key' = $llave }
if ($p1.Status -ne 200) { Fallar ('pago de la cuota 1: se esperaba 200 y llegó ' + $p1.Status + ' ' + $p1.Texto) }
Ok ('cuota 1 pagada (saldo pendiente ' + $p1.Json.saldoPendiente + ')')

# ---------------------------------------------------------------------
# 8. La misma llave: pago duplicado
# ---------------------------------------------------------------------
$p2 = Invocar 'POST' $rutaPago $null $tokenCliente @{ 'Idempotency-Key' = $llave }
if ($p2.Status -ne 409 -or $p2.Json.codigo -ne 'PAGO_DUPLICADO') {
    Fallar ('llave repetida: se esperaba 409 PAGO_DUPLICADO y llegó ' + $p2.Status + ' ' + $p2.Texto)
}
Ok 'la misma Idempotency-Key responde 409 PAGO_DUPLICADO'

# ---------------------------------------------------------------------
# 9. Segunda solicitud y rechazo con motivo
# ---------------------------------------------------------------------
$s2 = Invocar 'POST' '/api/solicitudes' @{ monto = 2000000; plazoMeses = 6; ingresosMensuales = 8000000 } $tokenCliente
if ($s2.Status -ne 201) { Fallar ('segunda solicitud: ' + $s2.Status + ' ' + $s2.Texto) }
$motivo = "Prueba de humo $marca"
$rz = Invocar 'POST' ('/api/solicitudes/' + $s2.Json.id + '/rechazo') @{ motivo = $motivo } $tokenAnalista
if ($rz.Status -ne 200 -or $rz.Json.estado -ne 'RECHAZADA') {
    Fallar ('rechazar: se esperaba 200 RECHAZADA y llegó ' + $rz.Status + ' ' + $rz.Texto)
}
Ok ('segunda solicitud ' + $s2.Json.id + ' rechazada con motivo')

# ---------------------------------------------------------------------
# 10. Notificaciones de esta ejecución
#     Solo se consideran las notificaciones cuyo id no estaba en la lista
#     al empezar (paso 2), para no confundir lo de ejecuciones anteriores
#     ni depender del reloj del contenedor.
# ---------------------------------------------------------------------
$esperados = @('SOLICITUD_APROBADA', 'CREDITO_DESEMBOLSADO', 'PAGO_APLICADO', 'SOLICITUD_RECHAZADA')
$script:faltan = @()
$notif = Esperar {
    $r = Invocar 'GET' '/api/notificaciones' $null $tokenCliente
    if ($r.Status -ne 200 -or $null -eq $r.Json) { return $null }
    # Solo cuentan las notificaciones que no existían al empezar.
    $lista = @(@($r.Json) | Where-Object { $notifPrevias -notcontains $_.id })
    $tipos = @($lista | ForEach-Object { $_.tipo })
    $script:faltan = @($esperados | Where-Object { $tipos -notcontains $_ })
    if ($script:faltan.Count -eq 0) { return $lista }
    return $null
}
if ($null -eq $notif) { Fallar ('faltan notificaciones de tipo: ' + ($script:faltan -join ', ')) }
Ok ('notificaciones recibidas: ' + ($esperados -join ', '))

Write-Host ''
Write-Host 'Prueba de humo completada: todos los pasos OK.'
exit 0
