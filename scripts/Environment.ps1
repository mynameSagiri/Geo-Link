$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
$state = if ($env:GEOLINK_DATA) { $env:GEOLINK_DATA } else { Join-Path $env:LOCALAPPDATA 'GeoLinkDesktop' }
$cluster = Join-Path $state 'postgres'
$secretFile = Join-Path $state 'db-password'
$configFile = Join-Path $state 'db-config.json'
$accessFile = Join-Path $state 'Доступ-к-базе.txt'
$apiPort = if ($env:GEOLINK_PORT) { [int]$env:GEOLINK_PORT } else { 18763 }
$dbHost = '127.0.0.1'
$dbRole = 'geolink'
$dbName = 'geolink'
$dbPort = 55437
if (Test-Path -LiteralPath $configFile) {
    $dbConfig = Get-Content -LiteralPath $configFile -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($dbConfig.role) { $dbRole = [string]$dbConfig.role }
    if ($dbConfig.database) { $dbName = [string]$dbConfig.database }
    if ($dbConfig.port) { $dbPort = [int]$dbConfig.port }
}
if ($env:GEOLINK_DB_USER) { $dbRole = $env:GEOLINK_DB_USER }
if ($env:GEOLINK_DB_PORT) { $dbPort = [int]$env:GEOLINK_DB_PORT }
function Get-PgBin {
    if ($env:GEOLINK_PG_BIN) { return $env:GEOLINK_PG_BIN }
    $pg = Get-Command pg_ctl.exe -ErrorAction SilentlyContinue
    if ($pg) { return (Split-Path $pg.Source) }
    $found = Get-ChildItem "$env:ProgramFiles\PostgreSQL\*\bin\pg_ctl.exe" -ErrorAction SilentlyContinue |
        Sort-Object { [int]$_.Directory.Parent.Name } -Descending | Select-Object -First 1
    if (!$found) { throw 'Install PostgreSQL for Windows or set GEOLINK_PG_BIN to its bin directory.' }
    return $found.DirectoryName
}
function Get-JavaBin {
    foreach ($dir in @("$project\runtime\bin","$env:JAVA_HOME\bin")) {
        if (Test-Path "$dir\java.exe") { return $dir }
    }
    $java = Get-Command java.exe -ErrorAction SilentlyContinue
    if (!$java) { throw 'Java 21 is required. Set JAVA_HOME to a JDK 21 directory.' }
    return (Split-Path $java.Source)
}
function Test-Server {
    try {
        $request = [Net.HttpWebRequest]::Create("http://127.0.0.1:$apiPort/api/health")
        $request.Proxy = $null
        $request.Timeout = 2000
        $response = $request.GetResponse()
        try {
            $reader = New-Object IO.StreamReader($response.GetResponseStream())
            try { $result = $reader.ReadToEnd() | ConvertFrom-Json } finally { $reader.Dispose() }
        } finally { $response.Dispose() }
        return ($result.service -eq 'GeoLink' -and $result.status -eq 'ok')
    } catch { return $false }
}
function Get-DbPassword {
    if (!(Test-Path -LiteralPath $secretFile)) { return $null }
    return [IO.File]::ReadAllText($secretFile).Trim()
}
function Test-PortFree([int]$Port) {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $Port)
    try { $listener.Start(); return $true }
    catch { return $false }
    finally { try { $listener.Stop() } catch { } }
}
