param([switch]$Quiet)
. "$PSScriptRoot\Environment.ps1"
if (!(Test-Path -LiteralPath $state)) { New-Item -ItemType Directory -Path $state -Force | Out-Null }

$serverName = 'GeoLink (локальная база)'
$desktopUser = if ($env:GEOLINK_PGADMIN_USER) { $env:GEOLINK_PGADMIN_USER } else { 'pgadmin4@pgadmin.org' }

function Write-Step($text) { if (!$Quiet) { Write-Host $text -ForegroundColor DarkGray } }

function Find-PgAdmin {
    $found = @()
    $command = Get-Command pgAdmin4.exe -ErrorAction SilentlyContinue
    if ($command) { $found += $command.Source }
    $found += (Get-ChildItem "$env:ProgramFiles\PostgreSQL\*\pgAdmin 4\runtime\pgAdmin4.exe" -ErrorAction SilentlyContinue |
        Sort-Object { [int]$_.Directory.Parent.Parent.Name } -Descending | ForEach-Object FullName)
    $found += (Get-ChildItem "$env:ProgramFiles\pgAdmin 4\runtime\pgAdmin4.exe","${env:ProgramFiles(x86)}\pgAdmin 4\runtime\pgAdmin4.exe" -ErrorAction SilentlyContinue | ForEach-Object FullName)
    foreach ($exe in $found) {
        if (!(Test-Path -LiteralPath $exe)) { continue }
        $runtime = Split-Path -Parent $exe
        $directory = Split-Path -Parent $runtime
        if (Test-Path "$directory\web\setup.py") {
            return [pscustomobject]@{ Exe = $exe; Directory = $directory; Python = "$directory\python\python.exe" }
        }
    }
    return $null
}

function Get-PgAdminDbPath { return (Join-Path $env:APPDATA 'pgAdmin\pgadmin4.db') }

function Invoke-PgAdminPython($info, $arguments) {
    $pgBin = Split-Path -Parent (Get-PgBin)
    $savedPath = $env:PATH
    $env:PATH = "$($info.Directory)\runtime;$($info.Directory)\python;$pgBin;$savedPath"
    Push-Location "$($info.Directory)\web"
    try { & $info.Python $arguments }
    finally { Pop-Location; $env:PATH = $savedPath }
}

function ConvertTo-AsciiJson($text) {
    # pgAdmin reads servers.json with the system code page, so non-ASCII text must be escaped.
    return [regex]::Replace($text, '[^\x00-\x7F]', { param($match) '\u{0:x4}' -f [int][char]$match.Value })
}

function Write-ServerDefinition {
    $payload = [ordered]@{
        Servers = [ordered]@{
            '1' = [ordered]@{
                Name                 = $serverName
                Group                = 'GeoLink'
                Host                 = $dbHost
                Port                 = [int]$dbPort
                MaintenanceDB        = $dbName
                Username             = $dbRole
                ConnectionParameters = [ordered]@{ sslmode = 'prefer'; connect_timeout = 10 }
            }
        }
    }
    $json = ConvertTo-AsciiJson ($payload | ConvertTo-Json -Depth 6)
    [IO.File]::WriteAllText((Join-Path $state 'pgadmin-server.json'), $json, (New-Object Text.UTF8Encoding($false)))
    return (Join-Path $state 'pgadmin-server.json')
}

function Register-PgAdminServer($info) {
    $dbFile = Get-PgAdminDbPath
    $definition = Write-ServerDefinition

    $probeFile = Join-Path $state 'pgadmin-probe.py'
    $probe = @'
import sqlite3, sys
db, name = sys.argv[1], sys.argv[2]
connection = sqlite3.connect(db)
try:
    count = connection.execute("select count(*) from server where name=?", (name,)).fetchone()[0]
    if count:
        connection.execute(
            "update server set host=?, port=?, username=?, maintenance_db=? where name=?",
            (sys.argv[3], int(sys.argv[4]), sys.argv[5], sys.argv[6], name))
        connection.commit()
        print(0)
    else:
        print(1)
except Exception:
    print(1)
finally:
    connection.close()
'@
    [IO.File]::WriteAllText($probeFile, $probe, (New-Object Text.ASCIIEncoding))

    $missing = ''
    try {
        $missing = (Invoke-PgAdminPython $info @($probeFile, $dbFile, $serverName, $dbHost, "$dbPort", $dbRole, $dbName) | Select-Object -Last 1)
    } catch { $missing = '1' }
    if ("$missing".Trim() -eq '0') {
        Write-Step 'Сервер GeoLink уже добавлен в pgAdmin, обновлены его параметры.'
        return $true
    }

    Write-Step 'Добавляем сервер GeoLink в список серверов pgAdmin…'
    $output = Invoke-PgAdminPython $info @("$($info.Directory)\web\setup.py", 'load-servers', $definition, '--user', $desktopUser) 2>&1
    if ("$output" -match 'Added') {
        Write-Step 'Сервер GeoLink добавлен в pgAdmin.'
        return $true
    }
    Write-Step ("pgAdmin не принял описание сервера: " + (($output | Select-Object -Last 2) -join ' '))
    return $false
}

function Show-ConnectionInfo {
    $password = Get-DbPassword
    Write-Host ''
    Write-Host 'Данные для входа в pgAdmin' -ForegroundColor Cyan
    Write-Host '--------------------------' -ForegroundColor DarkCyan
    Write-Host ('  Host:     ' + $dbHost)
    Write-Host ('  Port:     ' + $dbPort)
    Write-Host ('  Database: ' + $dbName)
    Write-Host ('  Username: ' + $dbRole)
    if ($password) { Write-Host ('  Пароль:   ' + $password) -ForegroundColor Green }
    else { Write-Host '  Пароль:   не задан' -ForegroundColor Yellow }
    Write-Host ''
    Write-Host ('  Эти же данные сохранены в файле: ' + $accessFile) -ForegroundColor DarkGray
}

$info = Find-PgAdmin
if (!$info) {
    Show-ConnectionInfo
    Write-Host ''
    Write-Host 'pgAdmin не найден на этом компьютере.' -ForegroundColor Yellow
    Write-Host 'Установите PostgreSQL для Windows вместе с pgAdmin или подключитесь через psql.' -ForegroundColor Yellow
    exit 1
}

$dbFile = Get-PgAdminDbPath
$definition = Write-ServerDefinition
if (Test-Path -LiteralPath $dbFile) {
    try { Register-PgAdminServer $info | Out-Null }
    catch { Write-Step ('Не удалось обновить список серверов: ' + $_.Exception.Message) }
} else {
    Write-Step ('pgAdmin ещё ни разу не запускался, поэтому сервер GeoLink не добавлен автоматически.')
    Write-Step ('Описание сервера для импорта сохранено в файле ' + $definition)
}

Write-Step 'Открываем pgAdmin…'
Start-Process -FilePath $info.Exe | Out-Null
if (!$Quiet) {
    Show-ConnectionInfo
    Write-Host ''
    Write-Host 'В pgAdmin слева откройте сервер «GeoLink (локальная база)».' -ForegroundColor Cyan
    Write-Host 'При первом подключении введите пароль из списка выше.' -ForegroundColor Cyan
    Write-Host 'Если такого сервера нет: Object → Register → Server… и введите данные выше.' -ForegroundColor DarkGray
    Write-Host 'Готовое описание сервера лежит в файле pgadmin-server.json рядом с данными подключения.' -ForegroundColor DarkGray
}
