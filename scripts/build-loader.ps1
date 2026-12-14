# =====================================================================
# ONYX Native Loader - build script (plain JDK, no Gradle needed)
#
# Compiles: loader-api -> onyx-api -> loader-impl
# Produces: build/classes per module + Gradle-compatible jars under
#           loader/onyx-loader-api/build/libs, api/onyx-api/build/libs and
#           loader/onyx-loader-impl/build/libs (so the Gradle cross-references
#           resolve without running Gradle).
#
# Usage:  pwsh ./scripts/build-loader.ps1        (or .\scripts\build-loader.ps1)
# =====================================================================
$ErrorActionPreference = "Stop"

# --- resolve paths ---------------------------------------------------
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$root      = Split-Path -Parent $scriptDir          # onyx-launcher
Set-Location $root

$clsSelftest = "loader/build/selftest/classes"      # combined classes (selftest layout)
$clsApi      = "loader/build/api-classes"
$clsOnyxApi  = "loader/build/onyx-api-classes"
$clsImpl     = "loader/build/impl-classes"
$asmCp       = ""
if (Test-Path "loader/libs/asm-9.7.jar") { $asmCp = ";loader/libs/asm-9.7.jar;loader/libs/asm-tree-9.7.jar;loader/libs/asm-commons-9.7.jar" }

Write-Output "==== ONYX build-loader: JDK ===="
$javaVersionLines = cmd /c "java -version 2>&1"
Write-Output ($javaVersionLines | Select-Object -First 1)

# --- 1. loader-api ---------------------------------------------------
New-Item -ItemType Directory -Force -Path $clsApi, $clsSelftest | Out-Null
$apiFiles = (Get-ChildItem -Recurse -Filter *.java "loader/onyx-loader-api/src/main/java").FullName
Write-Output "==== compiling onyx-loader-api ($($apiFiles.Count) files) ===="
& javac --release 8 -Xlint:-options -encoding UTF-8 -d $clsApi @apiFiles
& javac --release 8 -Xlint:-options -encoding UTF-8 -d $clsSelftest @apiFiles
if ($LASTEXITCODE -ne 0) { throw "onyx-loader-api compilation failed" }

# --- 2. onyx-api -----------------------------------------------------
New-Item -ItemType Directory -Force -Path $clsOnyxApi | Out-Null
$onyxApiFiles = (Get-ChildItem -Recurse -Filter *.java "api/onyx-api/src/main/java").FullName
Write-Output "==== compiling onyx-api ($($onyxApiFiles.Count) files) ===="
& javac --release 8 -Xlint:-options -encoding UTF-8 -d $clsOnyxApi -cp $clsApi @onyxApiFiles
& javac --release 8 -Xlint:-options -encoding UTF-8 -d $clsSelftest -cp $clsSelftest @onyxApiFiles
if ($LASTEXITCODE -ne 0) { throw "onyx-api compilation failed" }

# --- 3. loader-impl --------------------------------------------------
New-Item -ItemType Directory -Force -Path $clsImpl | Out-Null
$implFiles = (Get-ChildItem -Recurse -Filter *.java "loader/onyx-loader-impl/src/main/java").FullName
Write-Output "==== compiling onyx-loader-impl ($($implFiles.Count) files) ===="
& javac --release 8 -Xlint:-options -encoding UTF-8 -d $clsImpl    -cp "$clsApi$asmCp;$clsOnyxApi" @implFiles
& javac --release 8 -Xlint:-options -encoding UTF-8 -d $clsSelftest -cp "$clsSelftest$asmCp" @implFiles
if ($LASTEXITCODE -ne 0) { throw "onyx-loader-impl compilation failed" }

# --- 4. Gradle-compatible jars (so Gradle cross-refs resolve) ---------
Write-Output "==== packaging jars ===="
New-Item -ItemType Directory -Force -Path "loader/onyx-loader-api/build/libs", "api/onyx-api/build/libs", "loader/onyx-loader-impl/build/libs" | Out-Null
& jar --create --file "loader/onyx-loader-api/build/libs/onyx-loader-api-1.0.0.jar" -C $clsApi .
& jar --create --file "api/onyx-api/build/libs/onyx-api-1.0.0.jar" -C $clsOnyxApi .

# impl jar without the selftest package
$stage = "loader/build/impl-jar-stage"
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
Copy-Item -Recurse $clsImpl $stage
Remove-Item -Recurse -Force "$stage/net/onyx/loader/selftest" -ErrorAction SilentlyContinue
& jar --create --file "loader/onyx-loader-impl/build/libs/onyx-loader-impl-1.0.0.jar" -C $stage .
Remove-Item -Recurse -Force $stage

Write-Output "==== build-loader OK ===="
Write-Output "classes : $clsSelftest (also per-module under loader/build/*/classes)"
Write-Output "jars    : loader/onyx-loader-api/build/libs, api/onyx-api/build/libs, loader/onyx-loader-impl/build/libs"
if (-not $asmCp) {
    Write-Output "NOTE    : ASM 9.7 not present in loader/libs - access transformers are documented as unavailable"
}
