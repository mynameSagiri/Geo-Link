$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
$idea = Get-ChildItem "$env:ProgramFiles\JetBrains\IntelliJ IDEA*" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
if (!$env:JAVA_HOME -or !(Test-Path "$env:JAVA_HOME\bin\javac.exe")) {
    $jdk = Get-ChildItem "$env:USERPROFILE\.jdks\*21*\bin\javac.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jdk) { $env:JAVA_HOME = $jdk.Directory.Parent.FullName }
    elseif ($idea -and (Test-Path "$($idea.FullName)\jbr\bin\javac.exe")) { $env:JAVA_HOME = "$($idea.FullName)\jbr" }
    else { throw 'Set JAVA_HOME to a Java 21 JDK.' }
}
$maven = Get-Command mvn.cmd -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source
if (!$maven -and $idea) {
    $maven = Get-ChildItem "$($idea.FullName)\plugins\*\lib\maven3\bin\mvn.cmd" -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName
}
if (!$maven) { throw 'Install Maven 3.6.3+ or use the Maven tool window in IntelliJ IDEA.' }
& $maven -f "$project\pom.xml" package
exit $LASTEXITCODE
