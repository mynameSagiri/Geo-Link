param([switch]$ServerOnly,[switch]$ClientOnly,[switch]$NoPgAdmin)
. "$PSScriptRoot\Environment.ps1"
$java = Get-JavaBin
$serverJar = Join-Path $project 'server\target\server-1.4.0.jar'
$clientJar = Join-Path $project 'desktop\target\desktop-1.5.1.jar'
if (!(Test-Path $clientJar) -or !(Test-Path $serverJar)) { throw 'Build the project first: mvn clean package' }
$firstRun = $false
if (!$ClientOnly) {
    New-Item -ItemType Directory -Path $state -Force | Out-Null
    $lock = [IO.File]::Open((Join-Path $state 'startup.lock'),'OpenOrCreate','ReadWrite','None')
    try {
        $pg = Get-PgBin
        $newCluster = !(Test-Path "$cluster\PG_VERSION")
        if (!(Test-Path -LiteralPath $secretFile) -and !(Test-Path -LiteralPath $configFile)) {
            if (!$newCluster) { throw 'Database password file is missing.' }
            & "$PSScriptRoot\DbSetup.ps1" -FirstRun
            if ($LASTEXITCODE) { throw 'Database setup was cancelled.' }
            . "$PSScriptRoot\Environment.ps1"
            $pg = Get-PgBin
        }
        if (!(Test-Path -LiteralPath $secretFile)) { throw "Database password file is missing: $secretFile" }
        if ($newCluster) {
            & "$pg\initdb.exe" -D $cluster -U $dbRole --encoding=UTF8 --locale=C --auth=scram-sha-256 "--pwfile=$secretFile"
            if ($LASTEXITCODE) { throw 'PostgreSQL initialization failed.' }
            $firstRun = $true
        }
        & "$pg\pg_ctl.exe" -D $cluster status *> $null
        if ($LASTEXITCODE -ne 0) {
            & "$pg\pg_ctl.exe" -D $cluster -l "$state\postgres.log" -o "-h $dbHost -p $dbPort" -w start
            if ($LASTEXITCODE) { throw "PostgreSQL startup failed. See $state\postgres.log" }
        }
        $env:PGPASSWORD = Get-DbPassword
        try {
            $exists = & "$pg\psql.exe" -X -h $dbHost -p $dbPort -U $dbRole -d postgres -Atc "select 1 from pg_database where datname='$dbName'"
            if ($LASTEXITCODE) { throw 'Database connection failed.' }
            if ("$exists".Trim() -ne '1') {
                & "$pg\createdb.exe" -h $dbHost -p $dbPort -U $dbRole $dbName
                if ($LASTEXITCODE) { throw 'Database creation failed.' }
            }
            $env:GEOLINK_DB_PASSWORD = $env:PGPASSWORD
        } finally { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
        if (!(Test-Server)) {
            $env:GEOLINK_DB_USER = $dbRole
            $env:GEOLINK_DB_URL = "jdbc:postgresql://${dbHost}:$dbPort/$dbName"
            $env:GEOLINK_PORT = "$apiPort"
            $service = Start-Process "$java\java.exe" -WindowStyle Hidden -ArgumentList "`"-Dgeolink.state=$state`" -jar `"$serverJar`"" -WorkingDirectory $project -RedirectStandardOutput "$state\server.log" -RedirectStandardError "$state\server-error.log" -PassThru
            [IO.File]::WriteAllText("$state\server.pid","$($service.Id)")
            for ($i=0; $i -lt 45; $i++) {
                if (Test-Server) { break }
                if ($service.HasExited) { break }
                Start-Sleep -Milliseconds 500
            }
            if (!(Test-Server)) { throw "Server did not start. See $state\server.log and server-error.log." }
        }
    } finally { $lock.Dispose(); Remove-Item Env:GEOLINK_DB_PASSWORD -ErrorAction SilentlyContinue }
    if ($firstRun -and !$NoPgAdmin) {
        Write-Host ('Локальная база создана. Владелец: ' + $dbRole + ', порт: ' + $dbPort) -ForegroundColor Green
        Write-Host ('Данные подключения: ' + $accessFile) -ForegroundColor Green
        try { & "$PSScriptRoot\Open-PgAdmin.ps1" } catch { Write-Warning ('pgAdmin: ' + $_.Exception.Message) }
    }
}
if (!$ServerOnly) {
    if (!$env:GEOLINK_API) { $env:GEOLINK_API = "http://127.0.0.1:$apiPort/api" }
    $clientLib = Join-Path $project 'desktop\target\lib'
    $fxModules = (Get-ChildItem "$clientLib\javafx-*-win.jar" | ForEach-Object FullName) -join ';'
    $classPath = (@($clientJar) + @(Get-ChildItem "$clientLib\*.jar" | Where-Object Name -NotLike 'javafx-*' | ForEach-Object FullName)) -join ';'
    Start-Process "$java\javaw.exe" -ArgumentList "-Dfile.encoding=UTF-8 -Djava.net.useSystemProxies=true --module-path `"$fxModules`" --add-modules javafx.controls -cp `"$classPath`" ru.geolink.desktop.Launcher" -WorkingDirectory $project
}
