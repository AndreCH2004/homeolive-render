# Compatible con Windows PowerShell 5.1. Ejecutar contra una instalación local aislada.
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][uri]$BASE_URL,
    [Parameter(Mandatory = $true)][string]$Usuario,
    [string]$VariableClave = 'HOMEOLIVE_PRUEBAS_CLAVE',
    [ValidateRange(1, 10000)][int]$N = 30
)

$ErrorActionPreference = 'Stop'
$clave = [Environment]::GetEnvironmentVariable($VariableClave)
if ([string]::IsNullOrEmpty($clave)) {
    throw "Define la variable de entorno $VariableClave antes de ejecutar la prueba."
}
if (!$BASE_URL.IsAbsoluteUri -or $BASE_URL.Scheme -notin @('http', 'https') -or
    $BASE_URL.UserInfo -or $BASE_URL.Query -or $BASE_URL.Fragment) {
    throw 'BASE_URL debe ser una URL HTTP o HTTPS de la instalación de prueba.'
}
$base = $BASE_URL.AbsoluteUri.TrimEnd('/')

function Medir-Solicitud($Metodo, $Ruta, $Cookies, $EstadoEsperado, $Formulario = $null, [switch]$LeerHtml) {
    $solicitud = [Net.WebRequest]::CreateHttp($base + $Ruta)
    $solicitud.Method = $Metodo
    $solicitud.AllowAutoRedirect = $false
    $solicitud.AutomaticDecompression = [Net.DecompressionMethods]::None
    $solicitud.Headers['Accept-Encoding'] = 'gzip'
    $solicitud.CookieContainer = $Cookies
    $solicitud.Timeout = 30000
    $solicitud.ReadWriteTimeout = 30000
    $reloj = [Diagnostics.Stopwatch]::StartNew()
    $respuesta = $null
    $cuerpo = [IO.MemoryStream]::new()
    try {
        if ($null -ne $Formulario) {
            $datos = [Text.Encoding]::UTF8.GetBytes($Formulario)
            $solicitud.ContentType = 'application/x-www-form-urlencoded'
            $solicitud.ContentLength = $datos.Length
            $salida = $solicitud.GetRequestStream()
            try { $salida.Write($datos, 0, $datos.Length) } finally { $salida.Dispose() }
        }
        try {
            $respuesta = $solicitud.GetResponse()
        } catch [Net.WebException] {
            if ($_.Exception.Response) { $_.Exception.Response.Dispose() }
            throw "Falló $Metodo ${Ruta}. $($_.Exception.Message)"
        }
        if ([int]$respuesta.StatusCode -ne $EstadoEsperado) {
            throw "HTTP $([int]$respuesta.StatusCode) en $Metodo ${Ruta}. Se esperaba $EstadoEsperado."
        }
        $flujo = $respuesta.GetResponseStream()
        try { $flujo.CopyTo($cuerpo) } finally { $flujo.Dispose() }
        $reloj.Stop()
        $gzip = $respuesta.Headers['Content-Encoding'] -match '(?i)\bgzip\b'
        $html = $null
        if ($LeerHtml) {
            $cuerpo.Position = 0
            $contenido = $cuerpo
            if ($gzip) {
                $contenido = [IO.Compression.GZipStream]::new($cuerpo, [IO.Compression.CompressionMode]::Decompress, $true)
            }
            $lector = [IO.StreamReader]::new($contenido, [Text.Encoding]::UTF8, $true, 1024, $true)
            try { $html = $lector.ReadToEnd() }
            finally {
                $lector.Dispose()
                if ($gzip) { $contenido.Dispose() }
            }
        }
        [pscustomobject]@{
            Ms = $reloj.Elapsed.TotalMilliseconds
            Bytes = $cuerpo.Length
            Gzip = $gzip
            Html = $html
            Ubicacion = $respuesta.Headers['Location']
        }
    } finally {
        if ($respuesta) { $respuesta.Dispose() }
        $cuerpo.Dispose()
    }
}

function Percentil($Ordenados, $Proporcion) {
    $indice = [Math]::Max(0, [int][Math]::Ceiling($Ordenados.Count * $Proporcion) - 1)
    [Math]::Round($Ordenados[$indice], 2)
}

function Resumir($Ruta, $Muestras) {
    $tiempos = @($Muestras.Ms | Sort-Object)
    $tamanos = @($Muestras.Bytes | Sort-Object)
    [pscustomobject]@{
        Ruta = $Ruta
        N = $Muestras.Count
        Min_ms = Percentil $tiempos 0
        P50_ms = Percentil $tiempos 0.5
        P95_ms = Percentil $tiempos 0.95
        Max_ms = Percentil $tiempos 1
        Min_bytes = $tamanos[0]
        P50_bytes = Percentil $tamanos 0.5
        Max_bytes = $tamanos[-1]
        Gzip = "$(@($Muestras | Where-Object Gzip).Count)/$($Muestras.Count)"
    }
}

$inicios = [Collections.Generic.List[object]]::new()
$autenticaciones = [Collections.Generic.List[object]]::new()
for ($i = 0; $i -lt $N; $i++) {
    # Cada medición de login usa una sesión anónima nueva y su propio token CSRF.
    $cookies = [Net.CookieContainer]::new()
    $login = Medir-Solicitud 'GET' '/login' $cookies 200 -LeerHtml
    $campo = [regex]::Match($login.Html, '<input\b(?=[^>]*\bname="_csrf")[^>]*\bvalue="([^"]+)"', 'IgnoreCase')
    if (!$campo.Success) { throw 'No se encontró el token CSRF en el formulario de login.' }
    $token = [Net.WebUtility]::HtmlDecode($campo.Groups[1].Value)
    $formulario = 'usuario=' + [uri]::EscapeDataString($Usuario) +
        '&clave=' + [uri]::EscapeDataString($clave) + '&_csrf=' + [uri]::EscapeDataString($token)
    $entrada = Medir-Solicitud 'POST' '/login' $cookies 302 $formulario
    if ($entrada.Ubicacion -notmatch '/inicio$') { throw 'El login no redirigió a /inicio.' }
    $inicios.Add($login)
    $autenticaciones.Add($entrada)
}
$resultados = @(
    Resumir 'GET /login' $inicios
    Resumir 'POST /login' $autenticaciones
    foreach ($ruta in @('/inicio', '/admin-pedidos', '/resumen-pedidos', '/registro-pedidos', '/catalogo')) {
        $muestras = @(for ($i = 0; $i -lt $N; $i++) { Medir-Solicitud 'GET' $ruta $cookies 200 })
        Resumir "GET $ruta" $muestras
    }
)
$resultados | Format-Table -AutoSize
