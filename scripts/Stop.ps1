. "$PSScriptRoot\Environment.ps1"
if (Test-Path "$state\server.pid") {
    $serverId = [int][IO.File]::ReadAllText("$state\server.pid")
    $serverProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$serverId"
    if ($serverProcess -and $serverProcess.CommandLine.Contains("-Dgeolink.state=$state") -and $serverProcess.CommandLine.Contains('server-1.4.0.jar')) {
        Stop-Process -Id $serverId
        Wait-Process -Id $serverId -Timeout 15 -ErrorAction SilentlyContinue
    }
}
if (Test-Path "$cluster\PG_VERSION") {
    $pg = Get-PgBin
    & "$pg\pg_ctl.exe" -D $cluster status *> $null
    if ($LASTEXITCODE -eq 0) {
        & "$pg\pg_ctl.exe" -D $cluster -m fast -w stop
        if ($LASTEXITCODE) { throw 'Unable to stop the project database.' }
    }
}
