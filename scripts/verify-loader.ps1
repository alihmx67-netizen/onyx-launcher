# =====================================================================
# ONYX Native Loader - verification script (primary check, javac/java)
#
# Steps:
#   1. ensure ASM 9.7 libs exist in loader/libs (download attempt is
#      best-effort; the loader keeps working without ASM)
#   2. compile loader-api -> onyx-api -> loader-impl with javac
#      into loader/build/selftest/classes
#   3. run net.onyx.loader.selftest.OnyxLoaderSelfTest with java
#   4. fail (exit 1) on any selftest failure
#
# Usage:  .\scripts\verify-loader.ps1
# =====================================================================
$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$root      = Split-Path -Parent $scriptDir
Set-Location $root

Write-Output "==== ONYX verify-loader ===="

# --- 0. JDK check -----------------------------------------------------
$javaVersionLines = cmd /c "java -version 2>&1"
Write-Output ($javaVersionLines | Select-Object -First 1)
if ($LASTEXITCODE -ne 0) { throw "JDK not available in PATH" }

# --- 1. ASM libs (optional) -------------------------------------------
if (-not (Test-Path "loader/libs/asm-9.7.jar")) {
    Write-Output "---- downloading ASM 9.7 into loader/libs (best effort) ----"
    try {
        [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
        New-Item -ItemType Directory -Force -Path "loader/libs" | Out-Null
        $base = "https://repo1.maven.org/maven2/org/ow2/asm"
        foreach ($f in @("asm/9.7/asm-9.7.jar", "asm-tree/9.7/asm-tree-9.7.jar", "asm-commons/9.7/asm-commons-9.7.jar")) {
            $name = Split-Path $f -Leaf
            Invoke-WebRequest -Uri "$base/$f" -OutFile "loader/libs/$name" -UseBasicParsing -TimeoutSec 60
            Write-Output "downloaded $name ($((Get-Item "loader/libs/$name").Length) bytes)"
        }
    } catch {
        Write-Output "WARNING: ASM download failed ($($_.Exception.Message)) - continuing without ASM"
        Write-Output "         access transformations will report clearly that ASM libs are required"
    }
} else {
    Write-Output "---- ASM 9.7 present in loader/libs ----"
}

# --- 2. compile (api -> impl order) -----------------------------------
Write-Output "---- compiling with javac ----"
& powershell -ExecutionPolicy Bypass -File "scripts/build-loader.ps1"
if ($LASTEXITCODE -ne 0) { throw "build-loader.ps1 failed" }

# --- 3. selftest -------------------------------------------------------
Write-Output "---- running net.onyx.loader.selftest.OnyxLoaderSelfTest ----"
$cp = "loader/build/selftest/classes"
if (Test-Path "loader/libs/asm-9.7.jar") { $cp = "$cp;loader/libs/asm-9.7.jar;loader/libs/asm-tree-9.7.jar;loader/libs/asm-commons-9.7.jar" }
& java -cp $cp net.onyx.loader.selftest.OnyxLoaderSelfTest
$selftestExit = $LASTEXITCODE

# --- 4. verdict ---------------------------------------------------------
Write-Output ""
if ($selftestExit -eq 0) {
    Write-Output "==== VERIFY-LOADER: SUCCESS (selftest exit code 0) ===="
    exit 0
} else {
    Write-Output "==== VERIFY-LOADER: FAILED (selftest exit code $selftestExit) ===="
    exit 1
}
