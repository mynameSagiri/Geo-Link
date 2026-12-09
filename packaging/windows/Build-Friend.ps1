$ErrorActionPreference = 'Stop'
$project = (Resolve-Path "$PSScriptRoot\..\..").Path
$invitePath = Join-Path $project 'friend-access\Friend-Invite.txt'
$invite = [IO.File]::ReadAllText($invitePath).Trim()
if (!$invite.StartsWith('https://') -or !$invite.EndsWith('/api')) {
    throw 'Start friend access and wait for an invitation URL before building.'
}
$stage = Join-Path ([IO.Path]::GetTempPath()) ('geolink-package-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage | Out-Null
try {
    Copy-Item "$project\runtime" "$stage\runtime" -Recurse
    Copy-Item "$project\desktop\target\lib" "$stage\lib" -Recurse
    Copy-Item "$project\desktop\target\desktop-1.5.1.jar" "$stage\client.jar"
    & tar.exe -a -cf "$stage\payload.zip" -C $stage runtime lib client.jar
    if ($LASTEXITCODE) { throw 'Could not create client package.' }
    [IO.File]::WriteAllText("$stage\invite.txt",$invite)
    [IO.File]::WriteAllText("$stage\payload.id",(Get-FileHash "$stage\payload.zip").Hash)
    $compiler = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
    & $compiler /nologo /optimize+ /target:winexe "/win32icon:$PSScriptRoot\GeoLinkShortcut.ico" /platform:x64 /codepage:65001 /reference:System.Windows.Forms.dll /reference:System.Drawing.dll /reference:System.IO.Compression.dll /reference:System.Web.Extensions.dll "/resource:$stage\invite.txt,invite" "/resource:$stage\payload.id,payload.id" "/resource:$stage\payload.zip,payload.zip" "/out:$stage\GeoLink.exe" "$PSScriptRoot\FriendLauncher.cs"
    if ($LASTEXITCODE) { throw 'Could not build launcher.' }
    Copy-Item "$stage\GeoLink.exe" "$project\GeoLink.exe" -Force
} finally {
    $tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\') + '\'
    $verified = [IO.Path]::GetFullPath($stage)
    if ($verified.StartsWith($tempRoot,[StringComparison]::OrdinalIgnoreCase) -and [IO.Path]::GetFileName($verified) -match '^geolink-package-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $verified -Recurse -Force
    }
}
