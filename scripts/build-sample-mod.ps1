# =====================================================================
# ONYX Native Loader - sample mod builder (plain JDK)
#
# Builds sample-mods/onyx-first-mod into a ready ONYX mod jar:
#   sample-mods/onyx-first-mod/build/libs/onyx-first-mod-1.0.0.jar
#
# Requires the loader classes (run scripts/build-loader.ps1 once).
# Usage:  .\scripts\build-sample-mod.ps1
# =====================================================================
$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$root      = Split-Path -Parent $scriptDir
Set-Location $root

$modDir    = "sample-mods/onyx-first-mod"
$classes   = "$modDir/build/classes"
$jarsDir   = "$modDir/build/libs"
$jarFile   = "$jarsDir/onyx-first-mod-1.0.0.jar"
$loaderCp  = "loader/build/selftest/classes"

# make sure loader classes exist
if (-not (Test-Path "$loaderCp/net/onyx/loader/api/OnyxModInitializer.class")) {
    Write-Output "loader classes not found - building them first..."
    & powershell -ExecutionPolicy Bypass -File "scripts/build-loader.ps1"
    if ($LASTEXITCODE -ne 0) { throw "build-loader.ps1 failed" }
}

Write-Output "==== building sample mod: onyx-first-mod ===="
New-Item -ItemType Directory -Force -Path $classes, $jarsDir | Out-Null

# clean previous output
if (Test-Path $classes) { Remove-Item -Recurse -Force "$classes/*" -ErrorAction SilentlyContinue }

$sources = (Get-ChildItem -Recurse -Filter *.java "$modDir/src/main/java").FullName
Write-Output "compiling $($sources.Count) source file(s) (--release 21 for wide compatibility)"
# javac @argfile: robust against paths containing spaces (PowerShell 5.1 quoting quirks)
$argFile = "$modDir/build/sources.txt"
New-Item -ItemType Directory -Force -Path "$modDir/build" | Out-Null
$sources | ForEach-Object { '"{0}"' -f ($_ -replace '\\', '/') } | Set-Content -Path $argFile -Encoding Ascii
& javac -encoding UTF-8 --release 21 -d $classes -cp $loaderCp "@$argFile"
if ($LASTEXITCODE -ne 0) { throw "sample mod compilation failed" }

# package: classes at root + onyx.mod.json at root
if (Test-Path $jarFile) { Remove-Item -Force $jarFile }
& jar --create --file $jarFile -C $classes . -C $modDir onyx.mod.json
if ($LASTEXITCODE -ne 0) { throw "jar packaging failed" }

Write-Output "---- jar contents ----"
& jar tf $jarFile

Write-Output ""
Write-Output "==== sample mod ready: $jarFile ===="
Write-Output "try it (loader-only mode, no game needed):"
Write-Output '  java -Donyx.modsDir="sample-mods/onyx-first-mod/demo-mods" -cp "loader/build/selftest/classes;loader/libs/*" net.onyx.loader.OnyxLoaderBootstrap'
Write-Output "  (copy the jar into that mods directory first)"
