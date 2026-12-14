# =====================================================================
# ONYX Native Client - verification script (primary check, javac/java)
#
# Steps:
#   1. compile onyx-api sources into client\deps\api-classes with javac
#      (api\build\classes does not exist -> per README the client rebuilds
#      the API classes itself, same style as scripts/build-loader.ps1)
#   2. compile all client sources into client\build\classes against the
#      real API classpath: loader\build\selftest\classes + client\deps\api-classes
#   3. run net.onyx.client.selftest.OnyxClientSelfTest with java
#   4. package client\build\libs\onyx-client-1.0.0.jar (classes + onyx.mod.json
#      at the jar root) and verify the packaging
#   5. fail (exit 1) on any step
#
# The JNA jars (client\libs\jna-*.jar) are required on the classpath for the
# overlay code to compile and run; they are downloaded to client\libs.
#
# Usage:  .\scripts\verify-client.ps1          (from the onyx-launcher root)
#         .\scripts\verify-client.ps1 -Smoke   (+ native overlay smoke test)
# =====================================================================
param(
    [switch]$Smoke
)
$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$root      = Split-Path -Parent $scriptDir
Set-Location $root

Write-Output "==== ONYX verify-client ===="

# --- 0. JDK check + JNA libs --------------------------------------------
$javaVersionLines = cmd /c "java -version 2>&1"
Write-Output ($javaVersionLines | Select-Object -First 1)
if ($LASTEXITCODE -ne 0) { throw "JDK not available in PATH" }

# JNA jars for the overlay (downloaded to client\libs - required to compile)
$libsJars = @("client\libs\jna-5.14.0.jar", "client\libs\jna-platform-5.14.0.jar") |
    Where-Object { Test-Path $_ }
$missingLibs = @("client\libs\jna-5.14.0.jar", "client\libs\jna-platform-5.14.0.jar") |
    Where-Object { -not (Test-Path $_) }
if ($missingLibs.Count -gt 0) {
    $libList = $missingLibs -join ", "
    throw "JNA jar(s) missing in client\libs (download from Maven Central): $libList"
}
$libCp = $libsJars -join ";"
Write-Output ("JNA libs on the classpath: " + ($libsJars -join ", "))

# --- 1. rebuild onyx-api classes for the client -----------------------
Write-Output "---- recompiling onyx-api into client\deps\api-classes ----"
New-Item -ItemType Directory -Force -Path "client\deps\api-classes" | Out-Null
Remove-Item -Recurse -Force "client\deps\api-classes\*" -ErrorAction SilentlyContinue
$apiSources   = (Get-ChildItem -Recurse -Filter *.java "api\onyx-api\src\main\java").FullName
$apiClasspath = "loader\build\selftest\classes"   # contains net.onyx.loader.api
# Java 8 bytecode everywhere: the platform (loader+api) AND the client are
# class v52, so the same jar loads on Java 8 through the latest JVM.
& javac -encoding UTF-8 --release 8 -Xlint:-options -d "client\deps\api-classes" -cp $apiClasspath @apiSources
if ($LASTEXITCODE -ne 0) { throw "onyx-api recompilation failed" }
Write-Output ("onyx-api classes: " + (Get-ChildItem -Recurse -Filter *.class "client\deps\api-classes").Count)

# --- 2. compile the client -------------------------------------------
Write-Output "---- compiling client sources (javac @argfile) ----"
New-Item -ItemType Directory -Force -Path "client\build" | Out-Null
$sourcesArgFile = "client\build\sources.txt"
# javac argfiles: use forward slashes (backslashes are read as escapes) and no BOM
$sourceFiles = (Get-ChildItem -Recurse -Filter *.java "client\src\main\java").FullName |
    ForEach-Object { "`"$(($_ -replace '\\', '/'))`"" }
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllLines((Join-Path (Get-Location) $sourcesArgFile), $sourceFiles, $utf8NoBom)
Write-Output ("client sources: " + $sourceFiles.Count + " files")

New-Item -ItemType Directory -Force -Path "client\build\classes" | Out-Null
Remove-Item -Recurse -Force "client\build\classes\*" -ErrorAction SilentlyContinue
# --release 8: the client jar must carry class v52 (Java 8) so old-version
# games running on Java 8 can load it (no UnsupportedClassVersionError).
# -Xlint:-options silences the "source/target 8 with a newer JDK" note.
& javac -encoding UTF-8 --release 8 -Xlint:-options `
    -cp "loader\build\selftest\classes;client\deps\api-classes;$libCp" `
    -d "client\build\classes" `
    "@$sourcesArgFile"
if ($LASTEXITCODE -ne 0) { throw "client compilation failed" }
$classCount = (Get-ChildItem -Recurse -Filter *.class "client\build\classes").Count
Write-Output "compiled client classes: $classCount"

# --- 3. self-test -------------------------------------------------------
Write-Output "---- running net.onyx.client.selftest.OnyxClientSelfTest ----"
& java -cp "client\build\classes;loader\build\selftest\classes;client\deps\api-classes;$libCp" `
    net.onyx.client.selftest.OnyxClientSelfTest
$selftestExit = $LASTEXITCODE

# --- 4. jar packaging ---------------------------------------------------
Write-Output "---- packaging onyx-client jar ----"
New-Item -ItemType Directory -Force -Path "client\build\libs" | Out-Null
$jarPath = "client\build\libs\onyx-client-1.0.0.jar"
if (Test-Path $jarPath) { Remove-Item -Force $jarPath }
& jar --create --file $jarPath -C "client\build\classes" .
if ($LASTEXITCODE -ne 0) { throw "jar creation failed" }
& jar --update --file $jarPath -C "client" "onyx.mod.json"
if ($LASTEXITCODE -ne 0) { throw "jar update (onyx.mod.json) failed" }

$jarEntries = & jar --list --file $jarPath
$hasModJson = $jarEntries -contains "onyx.mod.json"
$hasEntry   = $jarEntries -contains "net/onyx/client/OnyxClientMod.class"
if (-not $hasModJson) { throw "onyx.mod.json is NOT at the jar root" }
if (-not $hasEntry)   { throw "entrypoint class missing from the jar" }
$null = Get-Content "client\onyx.mod.json" -Raw | ConvertFrom-Json
Write-Output "jar OK: $jarPath ($((Get-Item $jarPath).Length) bytes, onyx.mod.json at root, entrypoint class present)"

# --- 5. optional native overlay smoke test (-Smoke) ----------------------
if ($Smoke) {
    Write-Output "---- running net.onyx.client.overlay.OverlaySmokeTest (8s, needs a desktop session) ----"
    & java -cp "client\build\classes;loader\build\selftest\classes;client\deps\api-classes;$libCp" `
        net.onyx.client.overlay.OverlaySmokeTest
    $smokeExit = $LASTEXITCODE
    if ($smokeExit -ne 0) {
        Write-Output "==== VERIFY-CLIENT: FAILED (smoke test exit code $smokeExit) ===="
        exit 1
    }
}

# --- 6. verdict ----------------------------------------------------------
Write-Output ""
if ($selftestExit -eq 0) {
    Write-Output "==== VERIFY-CLIENT: SUCCESS (selftest exit code 0, jar packaged) ===="
    exit 0
} else {
    Write-Output "==== VERIFY-CLIENT: FAILED (selftest exit code $selftestExit) ===="
    exit 1
}
