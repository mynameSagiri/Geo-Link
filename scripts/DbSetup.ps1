param([switch]$FirstRun)
. "$PSScriptRoot\Environment.ps1"

if (!(Test-Path -LiteralPath $state)) { New-Item -ItemType Directory -Path $state -Force | Out-Null }

function Write-Head($text) {
    Write-Host ''
    Write-Host $text -ForegroundColor Cyan
    Write-Host ('-' * $text.Length) -ForegroundColor DarkCyan
}
$stdinRedirected = [Console]::IsInputRedirected
function Read-Line {
    if ($stdinRedirected) {
        $line = [Console]::ReadLine()
        if ($null -eq $line) { throw 'Ввод завершён.' }
        return $line
    }
    return (Read-Host)
}
function Read-Default($prompt, $default) {
    Write-Host "$prompt " -NoNewline
    if ($default) { Write-Host "[$default] " -NoNewline -ForegroundColor DarkGray }
    $value = Read-Line
    if ([string]::IsNullOrWhiteSpace($value)) { return $default }
    return $value.Trim()
}
function Read-SecretValue($prompt) {
    if ($stdinRedirected) {
        Write-Host "$prompt " -NoNewline
        $line = [Console]::ReadLine()
        if ($null -eq $line) { throw 'Ввод завершён.' }
        return $line.Trim()
    }
    $secure = Read-Host $prompt -AsSecureString
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
}
function New-RandomPassword {
    $alphabet = 'abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789'
    $bytes = New-Object byte[] 24
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    -join ($bytes | ForEach-Object { $alphabet[$_ % $alphabet.Length] })
}
function Test-RoleName($value) { return ($value -match '^[a-z_][a-z0-9_]{0,30}$') }

function Save-DbSettings($RoleName, $DatabaseName, $Port, $Password) {
    [IO.File]::WriteAllText($secretFile, $Password)
    $data = [ordered]@{
        role      = $RoleName
        database  = $DatabaseName
        host      = $dbHost
        port      = [int]$Port
        createdAt = (Get-Date).ToString('yyyy-MM-dd HH:mm')
        createdBy = $env:USERNAME
    }
    [IO.File]::WriteAllText($configFile, ($data | ConvertTo-Json),
        (New-Object Text.UTF8Encoding($false)))
    Write-AccessFile -RoleName $RoleName -DatabaseName $DatabaseName -Port $Port -Password $Password
}

function Write-AccessFile($RoleName, $DatabaseName, $Port, $Password) {
    $lines = @(
        'GeoLink — доступ к локальной базе данных',
        '========================================',
        '',
        'Сервер (хост):    ' + $dbHost,
        'Порт:             ' + $Port,
        'База данных:      ' + $DatabaseName,
        'Владелец (роль):  ' + $RoleName,
        'Пароль:           ' + $Password,
        '',
        'Как подключиться из pgAdmin:',
        '  Object → Register → Server… и введите данные выше.',
        '  Или откройте pgAdmin командой Open-PgAdmin.cmd.',
        '',
        'Как подключиться из psql:',
        ('  "' + (Get-PgBin) + '\psql.exe" -h ' + $dbHost + ' -p ' + $Port + ' -U ' + $RoleName + ' -d ' + $DatabaseName),
        '',
        'Файл создан:      ' + (Get-Date).ToString('yyyy-MM-dd HH:mm'),
        'Компьютер:        ' + $env:COMPUTERNAME + ' / ' + $env:USERNAME,
        '',
        'Данные сохраняются в профиле Windows и не зависят от папки проекта.'
    )
    [IO.File]::WriteAllText($accessFile, ($lines -join "`r`n"), (New-Object Text.UTF8Encoding($true)))
}

function Show-DbSettings {
    $password = Get-DbPassword
    Write-Head 'Данные подключения к базе данных'
    Write-Host ('  Хост:            ' + $dbHost)
    Write-Host ('  Порт:            ' + $dbPort)
    Write-Host ('  База данных:     ' + $dbName)
    Write-Host ('  Владелец (роль): ' + $dbRole)
    if ($password) { Write-Host ('  Пароль:          ' + $password) } else { Write-Host '  Пароль:          не задан' -ForegroundColor Yellow }
    Write-Host ''
    Write-Host ('  Файл с этими данными: ' + $accessFile) -ForegroundColor DarkGray
    if (Test-Path -LiteralPath $accessFile) { Write-Host '  Его можно открыть и скопировать пароль в pgAdmin.' -ForegroundColor DarkGray }
}

function Invoke-FirstRunWizard {
    Write-Head 'Первый запуск GeoLink: создаём вашу собственную базу данных'
    Write-Host '  База данных будет создана на этом компьютере, в вашем профиле Windows.'
    Write-Host '  Владельцем базы станете вы: имя роли и пароль выбираете здесь.'
    Write-Host '  Эти данные понадобятся для входа в pgAdmin.'
    Write-Host ''

    $suggested = $env:USERNAME.ToLowerInvariant() -replace '[^a-z0-9_]', '_'
    if (!(Test-RoleName $suggested)) { $suggested = 'geolink' }
    while ($true) {
        $role = Read-Default 'Владелец базы (роль PostgreSQL):' $suggested
        if (Test-RoleName $role) { break }
        Write-Host '  Только строчные латинские буквы, цифры и подчёркивание, не с цифры.' -ForegroundColor Yellow
    }

    $database = Read-Default 'Имя базы данных:' 'geolink'
    if ($database -notmatch '^[a-z][a-z0-9_]{0,30}$') { $database = 'geolink' }

    while ($true) {
        $port = Read-Default 'Порт PostgreSQL на этом компьютере:' $dbPort
        $portNumber = 0
        if (![int]::TryParse($port, [ref]$portNumber) -or $portNumber -lt 1024 -or $portNumber -gt 65535) {
            Write-Host '  Порт должен быть числом от 1024 до 65535.' -ForegroundColor Yellow
            continue
        }
        if (!(Test-PortFree $portNumber)) {
            Write-Host "  Порт $portNumber уже занят. Выберите другой." -ForegroundColor Yellow
            continue
        }
        $port = $portNumber
        break
    }

    Write-Host ''
    Write-Host '  Пароль владельца базы. Нажмите Enter, чтобы программа придумала его сама.' -ForegroundColor DarkGray
    while ($true) {
        $password = Read-SecretValue '  Пароль:'
        if ([string]::IsNullOrEmpty($password)) {
            $password = New-RandomPassword
            Write-Host ('  Придуман пароль: ' + $password) -ForegroundColor Green
            Write-Host '  Сохраните его — он записан в файл с данными подключения.' -ForegroundColor DarkGray
            break
        }
        if ($password.Length -lt 8) {
            Write-Host '  Пароль должен быть не короче 8 символов.' -ForegroundColor Yellow
            continue
        }
        $again = Read-SecretValue '  Повторите пароль:'
        if ($password -ne $again) {
            Write-Host '  Пароли не совпали, попробуйте ещё раз.' -ForegroundColor Yellow
            continue
        }
        break
    }

    Write-Host ''
    Write-Head 'Проверьте данные'
    Write-Host ('  Владелец (роль): ' + $role)
    Write-Host ('  База данных:     ' + $database)
    Write-Host ('  Порт:            ' + $port)
    Write-Host ('  Пароль:          ' + $password)
    $answer = Read-Default 'Создать базу с этими данными? (Y/n):' 'Y'
    if ($answer -notmatch '^[yYдД]') {
        Write-Host 'Отменено. Запустите Start.cmd снова, чтобы повторить настройку.' -ForegroundColor Yellow
        return $false
    }

    Save-DbSettings -RoleName $role -DatabaseName $database -Port $port -Password $password
    Write-Host ''
    Write-Host ('  Настройки сохранены: ' + $configFile) -ForegroundColor Green
    Write-Host ('  Данные подключения:  ' + $accessFile) -ForegroundColor Green
    return $true
}

function Set-DbPassword {
    Show-DbSettings
    if (!(Test-Path "$cluster\PG_VERSION")) { Write-Host 'База ещё не создана. Запустите Start.cmd.' -ForegroundColor Yellow; return }
    $old = Get-DbPassword
    $new = Read-SecretValue 'Новый пароль владельца базы:'
    if ([string]::IsNullOrEmpty($new) -or $new.Length -lt 8) { Write-Host 'Пароль должен быть не короче 8 символов.' -ForegroundColor Yellow; return }
    $again = Read-SecretValue 'Повторите новый пароль:'
    if ($new -ne $again) { Write-Host 'Пароли не совпали.' -ForegroundColor Yellow; return }
    $sql = 'ALTER ROLE "' + $dbRole + '" WITH PASSWORD ''' + $new.Replace("'", "''") + ''';'
    $env:PGPASSWORD = $old
    try { & "$pg\psql.exe" -X -h $dbHost -p $dbPort -U $dbRole -d $dbName -v ON_ERROR_STOP=1 -c $sql }
    finally { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    if ($LASTEXITCODE) { Write-Host 'Не удалось сменить пароль. Проверьте, что база запущена.' -ForegroundColor Red; return }
    [IO.File]::WriteAllText($secretFile, $new)
    Write-AccessFile -RoleName $dbRole -DatabaseName $dbName -Port $dbPort -Password $new
    Write-Host 'Пароль изменён.' -ForegroundColor Green
}

function Set-DbPort {
    if (!(Test-Path "$cluster\PG_VERSION")) { Write-Host 'База ещё не создана. Запустите Start.cmd.' -ForegroundColor Yellow; return }
    $current = $dbPort
    $new = Read-Default 'Новый порт PostgreSQL:' $current
    $portNumber = 0
    if (![int]::TryParse($new, [ref]$portNumber) -or $portNumber -lt 1024 -or $portNumber -gt 65535) {
        Write-Host 'Порт должен быть числом от 1024 до 65535.' -ForegroundColor Yellow; return
    }
    if ($portNumber -ne $current -and !(Test-PortFree $portNumber)) {
        Write-Host "Порт $portNumber уже занят." -ForegroundColor Yellow; return
    }
    $data = Get-Content -LiteralPath $configFile -Raw -Encoding UTF8 | ConvertFrom-Json
    $data.port = [int]$portNumber
    [IO.File]::WriteAllText($configFile, ($data | ConvertTo-Json), (New-Object Text.UTF8Encoding($false)))
    Write-AccessFile -RoleName $dbRole -DatabaseName $dbName -Port $portNumber -Password (Get-DbPassword)
    & "$pg\pg_ctl.exe" -D $cluster status *> $null
    if ($LASTEXITCODE -eq 0) {
        & "$pg\pg_ctl.exe" -D $cluster -l "$state\postgres.log" -m fast -w restart -o "-h $dbHost -p $portNumber"
        if ($LASTEXITCODE) { Write-Host 'Не удалось перезапустить базу. Запустите Stop.cmd и Start.cmd.' -ForegroundColor Red; return }
    }
    Write-Host ('Новый порт: ' + $portNumber) -ForegroundColor Green
    Write-Host 'Закройте окно GeoLink и запустите Start.cmd заново, чтобы сервер подключился к базе.' -ForegroundColor Yellow
}

if ($FirstRun) {
    if (!(Invoke-FirstRunWizard)) { exit 1 }
    exit 0
}

$pg = Get-PgBin
if (!(Test-Path "$cluster\PG_VERSION")) {
    Write-Head 'База данных ещё не создана'
    Write-Host '  Запустите Start.cmd — при первом запуске мастер настройки создаст базу.'
    exit 1
}

while ($true) {
    Write-Head 'Настройка базы данных GeoLink'
    Write-Host '  1 — показать данные подключения (хост, порт, владелец, пароль)'
    Write-Host '  2 — сменить пароль владельца базы'
    Write-Host '  3 — сменить порт PostgreSQL'
    Write-Host '  4 — открыть pgAdmin'
    Write-Host '  0 — выход'
    Write-Host 'Ваш выбор: ' -NoNewline
    $choice = Read-Line
    switch ($choice.Trim()) {
        '1' { Show-DbSettings }
        '2' { Set-DbPassword }
        '3' { Set-DbPort }
        '4' { & "$PSScriptRoot\Open-PgAdmin.ps1" }
        '0' { exit 0 }
        default { Write-Host 'Введите номер пункта.' -ForegroundColor Yellow }
    }
}
